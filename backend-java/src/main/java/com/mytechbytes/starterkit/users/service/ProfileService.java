package com.mytechbytes.starterkit.users.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.audit.dto.AuditEntry;
import com.mytechbytes.starterkit.audit.service.AuditRecorder;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.common.text.Message;
import com.mytechbytes.starterkit.common.text.Text;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.files.service.FileService;
import com.mytechbytes.starterkit.files.service.Pictures;
import com.mytechbytes.starterkit.users.dto.Account;
import com.mytechbytes.starterkit.users.dto.Completion;
import com.mytechbytes.starterkit.users.dto.ProfileData;
import com.mytechbytes.starterkit.users.dto.ProfileField;
import com.mytechbytes.starterkit.users.dto.ProfileInput;
import com.mytechbytes.starterkit.users.entity.UserProfile;
import com.mytechbytes.starterkit.users.repository.UserProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** A person's own profile. It checks no permission: callers establish that the profile is theirs to change. */
@Service
public class ProfileService {

    /** The picture kept is this many pixels each way. */
    private static final int PICTURE_SIZE = 256;

    private final UserProfileRepository profiles;
    private final PlatformSettings platform;
    private final Translator translator;
    private final FileService files;
    private final Pictures pictures;
    private final AuditRecorder audit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    ProfileService(UserProfileRepository profiles, PlatformSettings platform, Translator translator, FileService files,
            Pictures pictures, AuditRecorder audit, TransactionTemplate transaction, Clock clock) {
        this.profiles = profiles;
        this.platform = platform;
        this.translator = translator;
        this.files = files;
        this.pictures = pictures;
        this.audit = audit;
        this.transaction = transaction;
        this.clock = clock;
    }

    private static ProfileData data(UserProfile p) {
        return new ProfileData(p.firstName(), p.lastName(), p.displayName(), p.designation(), p.company(),
                p.country(), p.timezone(), p.language(), p.address(), p.city(), p.postcode(), p.dateOfBirth(),
                p.customFields(), p.avatarFileId());
    }

    @Transactional(readOnly = true)
    public ProfileData profile(UUID userId) {
        return data(profiles.findById(userId).orElseThrow(ApiException::notFound));
    }

    @Transactional(readOnly = true)
    public List<ProfileField> fields() {
        return platform.profileFields();
    }

    private static String text(Map<String, Text> problems, String name, String value, int most) {
        var trimmed = value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > most) {
            problems.put(name, Text.of(Message.AT_MOST, Map.of("most", most)));
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static LocalDate day(String value) {
        try {
            return value.length() == 10 ? LocalDate.parse(value) : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean number(String value) {
        try {
            new BigDecimal(value);
            return value.length() <= 30;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private ProfileData check(ProfileInput in, Map<String, Text> problems) {
        var jobTitle = text(problems, "jobTitle", in.jobTitle(), 80);
        var company = text(problems, "company", in.company(), 80);
        var address = text(problems, "address", in.address(), 200);
        var city = text(problems, "city", in.city(), 80);
        var postcode = text(problems, "postcode", in.postcode(), 20);
        var first = text(problems, "firstName", in.firstName(), 80);
        var last = text(problems, "lastName", in.lastName(), 80);
        var display = text(problems, "name", in.name(), 80);
        if (display == null) {
            problems.put("name", Text.of(Message.ENTER_DISPLAY_NAME));
        }
        var country = in.country().strip().toUpperCase(Locale.ROOT);
        if (!country.isEmpty() && !country.matches("[A-Z]{2}")) {
            problems.put("country", Text.of(Message.CHOOSE_A_COUNTRY));
        }
        var timezone = in.timezone().strip();
        if (!ZoneId.getAvailableZoneIds().contains(timezone)) {
            problems.put("timezone", Text.of(Message.CHOOSE_TIMEZONE));
        }
        LocalDate born = null;
        if (!in.dateOfBirth().isBlank()) {
            born = day(in.dateOfBirth().strip());
            if (born == null || born.isAfter(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC))
                    || born.getYear() < 1900) {
                problems.put("dateOfBirth", Text.of(Message.DATE_IN_PAST));
            }
        }
        var custom = new LinkedHashMap<String, String>();
        var fields = platform.profileFields();
        for (var field : fields) {
            var name = "customFields." + field.key();
            var given = in.customFields().get(field.key());
            var value = given == null ? "" : given.strip();
            if (value.isEmpty()) {
                if (field.required()) {
                    problems.put(name, Text.of(Message.FILL_IN,
                            Map.of("label", field.label().toLowerCase(Locale.ROOT))));
                }
                continue;
            }
            var wrong = switch (field.type()) {
                case "number" -> number(value) ? null : Message.ENTER_NUMBER;
                case "date" -> day(value) != null ? null : Message.ENTER_DATE;
                case "select" -> field.options() != null && field.options().contains(value) ? null
                        : Message.CHOOSE_OPTION;
                default -> value.codePointCount(0, value.length()) <= 200 ? null : Message.MAX_200;
            };
            if (wrong != null) {
                problems.put(name, Text.of(wrong));
            }
            custom.put(field.key(), value);
        }
        // A value for a field that does not exist is a mistake, not something to drop quietly.
        for (var key : in.customFields().keySet()) {
            if (fields.stream().noneMatch(field -> field.key().equals(key))) {
                problems.put("customFields." + key, Text.of(Message.NO_SUCH_FIELD));
            }
        }
        return new ProfileData(first == null ? "" : first, last == null ? "" : last, display, jobTitle, company,
                country.isEmpty() ? null : country, timezone, in.language().strip(), address, city, postcode, born,
                custom, null);
    }

    private void checkLanguage(String language, Map<String, Text> problems) {
        if (!translator.languages().contains(language)) {
            problems.put("language", Text.of(Message.CHOOSE_LANGUAGE));
        }
    }

    private void record(String action, UUID userId) {
        audit.record(AuditEntry.of(AuditEntry.Category.ACCOUNT, action, "user", userId));
    }

    /** Saves a person's own changes: the whole form. */
    @Transactional
    public void update(UUID userId, ProfileInput input) {
        var problems = new LinkedHashMap<String, Text>();
        var next = check(input, problems);
        var profile = profiles.findById(userId).orElseThrow(ApiException::notFound);
        // A language no longer offered stays with whoever has it.
        if (!next.language().equals(profile.language())) {
            checkLanguage(next.language(), problems);
        }
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        // Values of fields the installation no longer asks for are kept.
        var custom = new LinkedHashMap<>(profile.customFields());
        platform.profileFields().forEach(field -> custom.remove(field.key()));
        custom.putAll(next.custom());
        profile.names(next.firstName(), next.lastName(), next.displayName(), next.jobTitle(), next.company(),
                next.country());
        profile.details(next.timezone(), next.language(), next.address(), next.city(), next.postcode(),
                next.dateOfBirth(), custom);
        record("profile.updated", userId);
    }

    /** Changes only the language a person reads the application in. */
    @Transactional
    public void setLanguage(UUID userId, String language) {
        var problems = new LinkedHashMap<String, Text>();
        checkLanguage(language == null ? "" : language, problems);
        if (!problems.isEmpty()) {
            throw ApiException.invalidInputs(problems);
        }
        profiles.findById(userId).orElseThrow(ApiException::notFound).language(language);
        record("profile.updated", userId);
    }

    private static ApiException pictureProblem(Message message) {
        return ApiException.invalid(Map.of("picture", message), message);
    }

    /** Replaces a person's picture with the middle of the uploaded one. */
    public void setPicture(UUID userId, byte[] upload) {
        byte[] picture;
        try {
            // Outside the transaction: decoding takes a while.
            picture = pictures.square(upload, PICTURE_SIZE);
        } catch (Pictures.Refused e) {
            throw pictureProblem(e.tooLarge() ? Message.PICTURE_PIXELS : Message.PICTURE_KIND);
        }
        transaction.executeWithoutResult(status -> {
            var profile = profiles.lock(userId).orElseThrow(ApiException::notFound);
            var saved = files.save(userId, FileService.AVATAR, "image/jpeg", ".jpg", picture);
            swap(profile, saved, "profile.picture_changed");
        });
    }

    /** Takes the picture away. */
    @Transactional
    public void removePicture(UUID userId) {
        var profile = profiles.lock(userId).orElseThrow(ApiException::notFound);
        if (profile.avatarFileId() != null) {
            swap(profile, null, "profile.picture_removed");
        }
    }

    private void swap(UserProfile profile, UUID next, String action) {
        var old = profile.avatarFileId();
        profile.avatar(next);
        profiles.flush(); // the old file is no longer pointed at before it goes
        if (old != null) {
            files.delete(old);
        }
        record(action, profile.userId());
    }

    /** What makes a profile complete: the things people look for, and the installation's required fields. */
    public static Completion completion(Account account, ProfileData profile, List<ProfileField> fields) {
        record Part(String label, boolean done) {
        }
        var parts = new ArrayList<Part>();
        parts.add(new Part("Picture", profile.avatarId() != null));
        parts.add(new Part("First name", !profile.firstName().isEmpty()));
        parts.add(new Part("Last name", !profile.lastName().isEmpty()));
        parts.add(new Part("Confirmed email", account.email() != null && account.emailVerifiedAt() != null));
        parts.add(new Part("Mobile number", account.phone() != null));
        parts.add(new Part("Job title", profile.jobTitle() != null && !profile.jobTitle().isEmpty()));
        parts.add(new Part("Company", profile.company() != null && !profile.company().isEmpty()));
        parts.add(new Part("Country", profile.country() != null && !profile.country().isEmpty()));
        for (var field : fields) {
            if (field.required()) {
                var value = profile.custom().get(field.key());
                parts.add(new Part(field.label(), value != null && !value.isEmpty()));
            }
        }
        var missing = parts.stream().filter(part -> !part.done()).map(Part::label).toList();
        return new Completion(100 * (parts.size() - missing.size()) / parts.size(), missing);
    }
}
