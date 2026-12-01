package com.mytechbytes.starterkit.auth.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mytechbytes.starterkit.auth.dto.Ceremony;
import com.mytechbytes.starterkit.auth.dto.Overview;
import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.auth.service.AccountService;
import com.mytechbytes.starterkit.auth.service.PasskeyService;
import com.mytechbytes.starterkit.auth.service.PhoneService;
import com.mytechbytes.starterkit.auth.service.ProviderService;
import com.mytechbytes.starterkit.common.access.RequiresPermission;
import com.mytechbytes.starterkit.security.controller.SessionCookies;
import com.mytechbytes.starterkit.security.service.FactorService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Where a signed-in person manages what they sign in with. Each concerns the caller's own account only. */
@RestController
class AccountController {

    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;
    private static final String READ = "own:security.security.read";
    private static final String CHANGE = "own:security.security.update";
    private static final String LEAVE = "own:profile.account.delete";

    record Proof(String currentPassword) {
    }

    record PasswordChange(String currentPassword, String newPassword) {
    }

    record EmailChange(String email, String currentPassword) {
    }

    record PhoneChange(String phone, String country, String currentPassword) {
    }

    record PhoneCode(String phone, String code) {
    }

    record CodeOnly(String code) {
    }

    record SecondProof(String currentPassword, String code) {
    }

    record RecoveryCodes(List<String> recoveryCodes) {
    }

    record NewPasskey(String ceremony, String name, JsonNode credential) {
    }

    record Connect(String next, String currentPassword) {
    }

    record Address(String url) {
    }

    private final AccountService account;
    private final PasskeyService passkeys;
    private final ProviderService providers;
    private final SessionCookies cookies;
    private final FlowCookies flows;

    AccountController(AccountService account, PasskeyService passkeys, ProviderService providers,
            SessionCookies cookies, FlowCookies flows) {
        this.account = account;
        this.passkeys = passkeys;
        this.providers = providers;
        this.cookies = cookies;
        this.flows = flows;
    }

    @RequiresPermission(READ)
    @GetMapping("/api/v1/security")
    Overview overview() {
        return account.overview();
    }

    @RequiresPermission(CHANGE)
    @DeleteMapping(path = "/api/v1/security/identities/{provider}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(@PathVariable String provider, @RequestBody Proof in) {
        account.disconnect(provider, in.currentPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/mfa/setup", consumes = JSON)
    FactorService.Enrollment setUp(@RequestBody Proof in) {
        return account.setUpTwoStep(in.currentPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/mfa/enable", consumes = JSON)
    RecoveryCodes enable(@RequestBody CodeOnly in) {
        return new RecoveryCodes(account.turnOnTwoStep(in.code()));
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/mfa/disable", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disable(@RequestBody SecondProof in) {
        account.turnOffTwoStep(in.currentPassword(), in.code());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/mfa/recovery-codes", consumes = JSON)
    RecoveryCodes recoveryCodes(@RequestBody SecondProof in) {
        return new RecoveryCodes(account.newRecoveryCodes(in.currentPassword(), in.code()));
    }

    /** Asked for by the application, which then sends the browser on. Being a change, no other site can start it. */
    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/auth/oauth/{provider}/link", consumes = JSON)
    Address connect(@PathVariable String provider, @RequestBody Connect in, HttpServletResponse response) {
        var departure = providers.connect(provider, in.next(), in.currentPassword());
        flows.depart(response, departure.binding(), departure.formPost());
        return new Address(departure.url());
    }

    @RequiresPermission(READ)
    @GetMapping("/api/v1/security/passkeys")
    Map<String, Object> listPasskeys() {
        return Map.of("items", passkeys.list(), "available", passkeys.usable());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/passkeys/options", consumes = JSON)
    Ceremony passkeyOptions(@RequestBody Proof in) {
        return passkeys.begin(in.currentPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/security/passkeys", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void addPasskey(@RequestBody NewPasskey in) {
        passkeys.add(in.ceremony(), in.name(), String.valueOf(in.credential()));
    }

    @RequiresPermission(CHANGE)
    @DeleteMapping(path = "/api/v1/security/passkeys/{passkeyId}", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePasskey(@PathVariable UUID passkeyId, @RequestBody Proof in) {
        passkeys.remove(passkeyId, in.currentPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/profile/password", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(@RequestBody PasswordChange in) {
        account.changePassword(in.currentPassword(), in.newPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/profile/email", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void email(@RequestBody EmailChange in) {
        account.requestEmailChange(in.email(), in.currentPassword());
    }

    @RequiresPermission(CHANGE)
    @PostMapping("/api/v1/profile/email/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resend() {
        account.resendEmailLink();
    }

    @RequiresPermission(CHANGE)
    @DeleteMapping("/api/v1/profile/email/pending")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel() {
        account.cancelEmailChange();
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/profile/phone/code", consumes = JSON)
    Responses.CodeSent phoneCode(@RequestBody PhoneChange in) {
        var phone = account.requestPhoneChange(in.phone(), in.country(), in.currentPassword());
        return new Responses.CodeSent(phone, PhoneService.CODE_RESEND.toSeconds(),
                PhoneService.CODE_LIFETIME.toSeconds());
    }

    @RequiresPermission(CHANGE)
    @PostMapping(path = "/api/v1/profile/phone/verify", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void phoneVerify(@RequestBody PhoneCode in) {
        account.confirmPhoneChange(in.phone(), in.code());
    }

    @RequiresPermission(CHANGE)
    @DeleteMapping(path = "/api/v1/profile/phone", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removePhone(@RequestBody Proof in) {
        account.removePhone(in.currentPassword());
    }

    @RequiresPermission(LEAVE)
    @PostMapping(path = "/api/v1/profile/deactivate", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deactivate(@RequestBody Proof in, HttpServletRequest request, HttpServletResponse response) {
        account.deactivate(in.currentPassword());
        cookies.clear(response);
    }

    @RequiresPermission(LEAVE)
    @PostMapping(path = "/api/v1/profile/delete", consumes = JSON)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestBody Proof in, HttpServletResponse response) {
        account.delete(in.currentPassword());
        cookies.clear(response);
    }
}
