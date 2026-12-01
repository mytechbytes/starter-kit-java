package com.mytechbytes.starterkit.auth.controller;

import java.util.List;
import com.mytechbytes.starterkit.common.modules.InstalledModule;
import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.auth.dto.AuthResult;
import com.mytechbytes.starterkit.auth.dto.Ceremony;
import com.mytechbytes.starterkit.auth.dto.Details;
import com.mytechbytes.starterkit.auth.dto.Requests;
import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.auth.service.Humans;
import com.mytechbytes.starterkit.auth.service.LoginService;
import com.mytechbytes.starterkit.auth.service.PasskeyService;
import com.mytechbytes.starterkit.auth.service.SecondStepService;
import com.mytechbytes.starterkit.auth.service.PhoneService;
import com.mytechbytes.starterkit.auth.service.ProviderService;
import com.mytechbytes.starterkit.auth.service.RecoveryService;
import com.mytechbytes.starterkit.auth.service.RegistrationService;
import com.mytechbytes.starterkit.auth.service.SessionViews;
import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.security.controller.SessionCookies;
import com.mytechbytes.starterkit.security.service.SessionService;
import com.mytechbytes.starterkit.security.service.SupportSessions;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Joining, signing in and recovery. */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    private final PlatformSettings platform;
    private final RegistrationService registrations;
    private final LoginService logins;
    private final RecoveryService recovery;
    private final PhoneService phones;
    private final ProviderService providers;
    private final SessionService sessions;
    private final SessionViews views;
    private final SessionCookies cookies;
    private final FlowCookies flows;
    private final PasskeyService passkeys;
    private final SecondStepService secondStep;
    private final Humans humans;

    private final SupportSessions supportViews;
    private final List<String> modules;

    AuthController(PlatformSettings platform, RegistrationService registrations, LoginService logins,
            RecoveryService recovery, PhoneService phones, ProviderService providers, SessionService sessions,
            SessionViews views, SessionCookies cookies, FlowCookies flows, PasskeyService passkeys,
            SecondStepService secondStep, Humans humans, SupportSessions supportViews, List<InstalledModule> installed) {
        this.modules = installed.stream().map(InstalledModule::name).sorted().toList();
        this.supportViews = supportViews;
        this.passkeys = passkeys;
        this.secondStep = secondStep;
        this.humans = humans;
        this.platform = platform;
        this.registrations = registrations;
        this.logins = logins;
        this.recovery = recovery;
        this.phones = phones;
        this.providers = providers;
        this.sessions = sessions;
        this.views = views;
        this.cookies = cookies;
        this.flows = flows;
    }

    /** Sends the outcome of a step, setting the cookies that go with it. */
    Responses.Result answer(AuthResult result, HttpServletResponse response) {
        Responses.Session session = null;
        switch (result.outcome()) {
            case SIGNED_IN -> {
                session = views.of(result.userId(), result.tokens().sessionId());
                cookies.set(response, result.tokens());
                // Whoever has just signed in is not looking as anyone.
                cookies.clearSupport(response);
                flows.clear(response, FlowCookies.LINK);
                flows.clear(response, FlowCookies.CHALLENGE);
            }
            case SECOND_STEP_REQUIRED -> flows.set(response, FlowCookies.CHALLENGE, result.pending(),
                    java.time.Duration.ofMinutes(5), "Lax");
            case REGISTRATION_REQUIRED -> flows.set(response, FlowCookies.REGISTRATION, result.pending(),
                    java.time.Duration.ofMinutes(30), "Lax");
            default -> { }
        }
        return new Responses.Result(result.outcome().wire(), session);
    }

    private String waitingLink(HttpServletRequest request, boolean asked) {
        return asked ? flows.value(request, FlowCookies.LINK) : null;
    }

    @OpenToAll
    @GetMapping("/config")
    Responses.Config config() {
        return new Responses.Config(platform.allowRegistration(), platform.registrationRequiredFields(),
                providers.offered(), phones.available() ? phones.countries() : null, passkeys.usable(),
                humans.siteKey().map(Responses.Captcha::new).orElse(null), modules);
    }

    @OpenToAll
    @PostMapping(path = "/register", consumes = JSON)
    Responses.Result register(@RequestBody Requests.Register in, HttpServletResponse response) {
        return answer(registrations.register(in.details(), in.password(), in.captchaToken()), response);
    }

    @OpenToAll
    @PostMapping(path = "/login", consumes = JSON)
    Responses.Result login(@RequestBody Requests.Login in, HttpServletRequest request, HttpServletResponse response) {
        return answer(logins.login(in.email(), in.password(), in.remember(), waitingLink(request, in.link()),
                in.captchaToken()), response);
    }

    @OpenToAll
    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void refresh(HttpServletRequest request, HttpServletResponse response) {
        var token = cookies.refresh(request);
        if (token.isEmpty()) {
            throw ApiException.unauthorized();
        }
        var tokens = sessions.refresh(token);
        if (tokens.isEmpty()) {
            cookies.clear(response);
            throw ApiException.unauthorized();
        }
        cookies.set(response, tokens.get());
    }

    @OpenToAll
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        // The browser forgets the sign-in even if the server cannot end it, and the answer then says so.
        cookies.clear(response);
        supportViews.end(cookies.support(request));
        sessions.end(cookies.access(request), cookies.refresh(request));
    }

    @SignedIn
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logoutEverywhere(HttpServletResponse response) {
        var who = Principal.current().orElseThrow(ApiException::unauthorized);
        sessions.endAll(who.userId(), SessionService.SIGNED_OUT_EVERYWHERE);
        cookies.clear(response);
    }

    @SignedIn
    @GetMapping("/me")
    Responses.Session me() {
        return views.of(Principal.current().orElseThrow(ApiException::unauthorized));
    }

    @OpenToAll
    @PostMapping(path = "/email/check", consumes = JSON)
    Responses.EmailLink checkEmail(@RequestBody Requests.Token in) {
        return registrations.checkLink(in.token());
    }

    @OpenToAll
    @PostMapping(path = "/email/verify", consumes = JSON)
    Responses.Result verifyEmail(@RequestBody Requests.VerifyEmail in, HttpServletResponse response) {
        return answer(registrations.verifyEmail(in.token(), in.password(), in.remember()), response);
    }

    @OpenToAll
    @PostMapping(path = "/verification/resend", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resend(@RequestBody Requests.Email in) {
        registrations.resend(in.email(), in.captchaToken());
    }

    @OpenToAll
    @PostMapping(path = "/password/forgot", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void forgot(@RequestBody Requests.Email in) {
        recovery.forgot(in.email(), in.captchaToken());
    }

    @OpenToAll
    @PostMapping(path = "/password/check", consumes = JSON)
    Responses.Address checkReset(@RequestBody Requests.Token in) {
        return new Responses.Address(recovery.check(in.token()));
    }

    @OpenToAll
    @PostMapping(path = "/password/reset", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody Requests.Reset in) {
        recovery.reset(in.token(), in.password());
    }

    @OpenToAll
    @PostMapping(path = "/otp/request", consumes = JSON)
    Responses.CodeSent requestCode(@RequestBody Requests.Code in) {
        var phone = phones.requestCode(in.phone(), in.country(), in.captchaToken());
        return new Responses.CodeSent(phone, PhoneService.CODE_RESEND.toSeconds(),
                PhoneService.CODE_LIFETIME.toSeconds());
    }

    @OpenToAll
    @PostMapping(path = "/otp/verify", consumes = JSON)
    Responses.Result verifyCode(@RequestBody Requests.VerifyCode in, HttpServletRequest request,
            HttpServletResponse response) {
        return answer(phones.verify(in.phone(), in.country(), in.code(), in.remember(),
                waitingLink(request, in.link())), response);
    }

    @OpenToAll
    @GetMapping("/registration")
    Responses.Registration registration(HttpServletRequest request) {
        var pending = registrations.pendingRegistration(flows.value(request, FlowCookies.REGISTRATION));
        return new Responses.Registration(pending.method(), pending.phone(), pending.email(), pending.emailLocked(),
                pending.firstName(), pending.lastName(), platform.registrationRequiredFields());
    }

    @OpenToAll
    @PostMapping(path = "/registration", consumes = JSON)
    Responses.Result completeRegistration(@RequestBody Details in, HttpServletRequest request,
            HttpServletResponse response) {
        var result = registrations.complete(flows.value(request, FlowCookies.REGISTRATION), in);
        flows.clear(response, FlowCookies.REGISTRATION);
        return answer(result, response);
    }

    @OpenToAll
    @GetMapping("/mfa")
    Map<String, Boolean> challenge(HttpServletRequest request) {
        return Map.of("passkey", secondStep.withPasskey(flows.value(request, FlowCookies.CHALLENGE)));
    }

    @OpenToAll
    @PostMapping(path = "/mfa/verify", consumes = JSON)
    Responses.Result secondStep(@RequestBody Requests.SecondStep in, HttpServletRequest request,
            HttpServletResponse response) {
        return answer(secondStep.complete(flows.value(request, FlowCookies.CHALLENGE), in.code()), response);
    }

    @OpenToAll
    @PostMapping("/passkey/options")
    Ceremony passkeyQuestion() {
        return passkeys.question();
    }

    @OpenToAll
    @PostMapping(path = "/passkey", consumes = JSON)
    Responses.Result passkey(@RequestBody Requests.Passkey in, HttpServletRequest request,
            HttpServletResponse response) {
        return answer(passkeys.signIn(in.ceremony(), String.valueOf(in.credential()), in.remember(),
                waitingLink(request, in.link())), response);
    }

    @OpenToAll
    @PostMapping("/mfa/passkey/options")
    Ceremony challengePasskeyQuestion(HttpServletRequest request) {
        return passkeys.challengeQuestion(flows.value(request, FlowCookies.CHALLENGE));
    }

    @OpenToAll
    @PostMapping(path = "/mfa/passkey", consumes = JSON)
    Responses.Result challengePasskey(@RequestBody Requests.PasskeyAnswer in, HttpServletRequest request,
            HttpServletResponse response) {
        return answer(passkeys.completeChallenge(flows.value(request, FlowCookies.CHALLENGE), in.ceremony(),
                String.valueOf(in.credential())), response);
    }

    @OpenToAll
    @GetMapping("/link")
    Responses.PendingLink pendingLink(HttpServletRequest request) {
        return providers.pendingLink(flows.value(request, FlowCookies.LINK));
    }
}
