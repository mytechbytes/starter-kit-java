package com.mytechbytes.starterkit.auth.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.auth.entity.CodeRecord;
import com.mytechbytes.starterkit.auth.repository.CodeRecordRepository;
import com.mytechbytes.starterkit.common.crypto.Keys;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.error.ErrorCode;
import com.mytechbytes.starterkit.common.id.Ids;
import com.mytechbytes.starterkit.common.ratelimit.RateLimit;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.web.RequestInfo;
import com.mytechbytes.starterkit.config.Settings;
import com.mytechbytes.starterkit.features.service.FeatureFlags;
import com.mytechbytes.starterkit.integration.sms.TextTransport;
import com.mytechbytes.starterkit.notifications.dto.Channel;
import com.mytechbytes.starterkit.notifications.dto.Event;
import com.mytechbytes.starterkit.security.dto.AuthMethod;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.AccountStatus;
import com.mytechbytes.starterkit.users.service.UserService;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Signing in and joining with a code sent to a mobile number. */
@Service
public class PhoneService {

    public static final Duration CODE_LIFETIME = Duration.ofMinutes(5);
    public static final Duration CODE_RESEND = Duration.ofMinutes(1);
    private static final int TRIES = 5;
    private static final String SIGN_IN = "sign_in";
    private static final String CHANGE = "change_phone";

    private static final RateLimit COOLDOWN = new RateLimit("otp_cooldown", 1, CODE_RESEND);
    private static final RateLimit PER_HOUR = new RateLimit("otp_phone_hour", 5, Duration.ofHours(1));
    private static final RateLimit PER_DAY = new RateLimit("otp_phone_day", 10, Duration.ofHours(24));
    private static final RateLimit FROM_ADDRESS = new RateLimit("otp_ip", 20, Duration.ofHours(1));
    private static final RateLimit TRIES_FROM_ADDRESS = new RateLimit("otp_verify_ip", 60, Duration.ofMinutes(15));

    private final Settings.Sms sms;
    private final TextTransport texts;
    private final FeatureFlags features;
    private final UserService users;
    private final PlatformSettings platform;
    private final Onboarding onboarding;
    private final RegistrationService registrations;
    private final SignIns signIns;
    private final AuthLimits limits;
    private final CodeStore codes;
    private final CodeRecordRepository records;
    private final Keys keys;
    private final Outbound outbound;
    private final Humans humans;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final PhoneNumberUtil numbers = PhoneNumberUtil.getInstance();

    PhoneService(Settings settings, TextTransport texts, FeatureFlags features, UserService users,
            PlatformSettings platform, Onboarding onboarding, RegistrationService registrations, SignIns signIns,
            AuthLimits limits, CodeStore codes, CodeRecordRepository records, Keys keys, Outbound outbound,
            Humans humans, TransactionTemplate transaction, Clock clock) {
        this.humans = humans;
        this.sms = settings.sms();
        this.texts = texts;
        this.features = features;
        this.users = users;
        this.platform = platform;
        this.onboarding = onboarding;
        this.registrations = registrations;
        this.signIns = signIns;
        this.limits = limits;
        this.codes = codes;
        this.records = records;
        this.keys = keys;
        this.outbound = outbound;
        this.transaction = transaction;
        this.clock = clock;
    }

    /** Whether signing in by mobile number can be used now: there is a way to send codes, and it is on. */
    public boolean available() {
        return texts.available() && features.enabled(FeatureFlags.MOBILE_SIGN_IN);
    }

    /** Where codes may be sent. */
    public Responses.Mobile countries() {
        var regions = sms.allowedCountries().isEmpty() ? numbers.getSupportedRegions() : sms.allowedCountries();
        var countries = regions.stream()
                .map(region -> new Responses.Country(region, "+" + numbers.getCountryCodeForRegion(region)))
                .filter(country -> !country.dialCode().equals("+0"))
                .sorted(Comparator.comparing(Responses.Country::code)).toList();
        return new Responses.Mobile(sms.defaultCountry(), countries);
    }

    private static ApiException phoneProblem(Message message) {
        return ApiException.invalid(Map.of("phone", message), message);
    }

    /** A number written either way, "+91 90000 00000" or as it is dialled in the country, in international form. */
    String parse(String number, String country) {
        if (!texts.available()) {
            throw ApiException.notFound();
        }
        var region = country == null || country.isEmpty() ? sms.defaultCountry() : country.toUpperCase(Locale.ROOT);
        try {
            var parsed = numbers.parse(number, region);
            if (!numbers.isValidNumber(parsed)) {
                throw phoneProblem(Message.INVALID_PHONE);
            }
            // A line that cannot receive text messages is refused where it can be told apart.
            switch (numbers.getNumberType(parsed)) {
                case MOBILE, FIXED_LINE_OR_MOBILE, PERSONAL_NUMBER -> { }
                default -> throw phoneProblem(Message.INVALID_PHONE);
            }
            if (!sms.allowedCountries().isEmpty()
                    && !sms.allowedCountries().contains(numbers.getRegionCodeForNumber(parsed))) {
                throw phoneProblem(Message.PHONE_COUNTRY);
            }
            return numbers.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164);
        } catch (NumberParseException e) {
            throw phoneProblem(Message.INVALID_PHONE);
        }
    }

    /** The first step of both signing in and joining. It answers the same whether or not the number has an account. */
    public String requestCode(String number, String country, String captcha) {
        features.require(FeatureFlags.MOBILE_SIGN_IN);
        var phone = parse(number, country);
        humans.messageAsked(Humans.CODE, captcha);
        countSending(phone);
        send(limits.subject(phone), phone, SIGN_IN, () -> users.findByPhone(phone));
        return phone;
    }

    /** Counts a code about to be sent against every limit on sending. */
    private void countSending(String phone) {
        limits.hit(FROM_ADDRESS, AuthLimits.caller());
        for (var limit : new RateLimit[] {COOLDOWN, PER_HOUR, PER_DAY}) {
            limits.hit(limit, limits.subject(phone));
        }
    }

    /** Makes a code, keeps its hash under key and sends it. owner is the account it concerns, if there is one. */
    private void send(String key, String phone, String purpose, Supplier<Optional<Account>> owner) {
        var code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        // The key is part of the hash, so that a code for one purpose is no use for another.
        codes.put(key, keys.mac("code", key, code), CODE_LIFETIME);
        transaction.executeWithoutResult(status -> {
            var account = owner.get();
            var now = clock.instant();
            records.save(new CodeRecord(Ids.next(), account.map(Account::id).orElse(null), purpose, phone,
                    RequestInfo.current().map(RequestInfo::address).orElse(null), now, now.plus(CODE_LIFETIME)));
            outbound.send(Channel.SMS, phone, account.map(Account::id).orElse(null), Event.SIGN_IN_CODE,
                    Map.of("Code", code, "Minutes", String.valueOf(CODE_LIFETIME.toMinutes())), CODE_LIFETIME,
                    account.orElse(null));
        });
    }

    /** Ties a code to one account changing to one number. */
    private String changeKey(UUID userId, String phone) {
        return limits.subject("change_phone", userId.toString(), phone);
    }

    /** Sends a code to a number an account is to be given. */
    void sendChangeCode(Account account, String phone) {
        countSending(phone);
        send(changeKey(account.id(), phone), phone, CHANGE, () -> Optional.of(account));
    }

    /** Refuses a code that is not the one sent for this change. */
    void checkChangeCode(Account account, String phone, String code) {
        limits.hit(TRIES_FROM_ADDRESS, AuthLimits.caller());
        var wrong = attempt(changeKey(account.id(), phone), phone, CHANGE, code);
        if (wrong.isPresent()) {
            throw wrong.get();
        }
    }

    private static ApiException wrongCode(ApiException refusal) {
        return refusal.recoded(ErrorCode.INVALID_CODE);
    }

    /** Checks a code against the one waiting under key, records the try, and says what was wrong, if anything. */
    private Optional<ApiException> attempt(String key, String phone, String purpose, String code) {
        var tried = codes.check(key, keys.mac("code", key, code == null ? "" : code.strip()), TRIES);
        var status = switch (tried.check()) {
            case RIGHT -> "verified";
            case WRONG -> "sent";
            case SPENT -> "locked";
            case MISSING -> null;
        };
        if (status != null) {
            transaction.executeWithoutResult(tx -> records.latestWaiting(phone, purpose, Limit.of(1))
                    .ifPresent(record -> record.tried(status, clock.instant())));
        }
        return switch (tried.check()) {
            case RIGHT -> Optional.empty();
            case WRONG -> Optional.of(wrongCode(ApiException.field("code", Message.CODE_WRONG, Map.of("n",
                    tried.remaining(), "tries", tried.remaining() == 1 ? Message.TRY : Message.TRIES))));
            case SPENT -> Optional.of(wrongCode(
                    ApiException.invalid(Map.of("code", Message.TOO_MANY_CODES), Message.TOO_MANY_CODES)));
            case MISSING -> Optional.of(wrongCode(
                    ApiException.invalid(Map.of("code", Message.CODE_EXPIRED), Message.CODE_EXPIRED)));
        };
    }

    /** A right code signs in the account of the number, or leads on to joining. */
    public AuthResult verify(String number, String country, String code, boolean remember, String link) {
        features.require(FeatureFlags.MOBILE_SIGN_IN);
        var phone = parse(number, country);
        limits.hit(TRIES_FROM_ADDRESS, AuthLimits.caller());
        var wrong = attempt(limits.subject(phone), phone, SIGN_IN, code);
        var account = users.findByPhone(phone);
        if (wrong.isPresent()) {
            signIns.failed(account.map(Account::id).orElse(null), phone, AuthMethod.OTP, "wrong_code");
            throw wrong.get();
        }
        if (account.isPresent()) {
            var found = account.get();
            if (found.status() == AccountStatus.PENDING) {
                var pendingAccount = found;
                found = transaction.execute(
                        tx -> Acting.as(pendingAccount.id(), () -> onboarding.activate(pendingAccount)));
            }
            return signIns.complete(found, AuthMethod.OTP, remember, phone, link);
        }
        if (!platform.allowRegistration()) {
            throw ApiException.of(ErrorCode.REGISTRATION_CLOSED, Message.REGISTRATION_CLOSED);
        }
        return registrations.await(new RegistrationService.Waiting(AuthMethod.OTP, phone, null, remember, "/"));
    }
}
