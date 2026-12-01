package com.mytechbytes.starterkit.auth.controller;

import com.mytechbytes.starterkit.auth.dto.Requests;
import com.mytechbytes.starterkit.auth.dto.InvitationOffer;
import com.mytechbytes.starterkit.auth.dto.Responses;
import com.mytechbytes.starterkit.auth.service.PlatformInvitations;
import com.mytechbytes.starterkit.auth.service.RegistrationService;
import com.mytechbytes.starterkit.common.access.OpenToAll;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Joining through an invitation, to a team or to the application. */
@RestController
class InvitedController {

    record Token(String token) {
    }

    record Acceptance(String token, String name, String password, boolean acceptTerms) {
    }

    private final RegistrationService registrations;
    private final PlatformInvitations invitations;
    private final AuthController auth;

    InvitedController(RegistrationService registrations, PlatformInvitations invitations, AuthController auth) {
        this.invitations = invitations;
        this.registrations = registrations;
        this.auth = auth;
    }

    @OpenToAll
    @PostMapping(path = "/api/v1/team-invitations/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    Responses.Result register(@RequestBody Requests.Invited in, HttpServletResponse response) {
        return auth.answer(registrations.registerInvited(in.token(), in.details(), in.password()), response);
    }

    @OpenToAll
    @PostMapping(path = "/api/v1/auth/invitations/check", consumes = MediaType.APPLICATION_JSON_VALUE)
    InvitationOffer check(@RequestBody Token in) {
        return invitations.check(in.token());
    }

    @OpenToAll
    @PostMapping(path = "/api/v1/auth/invitations/accept", consumes = MediaType.APPLICATION_JSON_VALUE)
    Responses.Result accept(@RequestBody Acceptance in, HttpServletResponse response) {
        return auth.answer(invitations.accept(in.token(), in.name(), in.password(), in.acceptTerms()), response);
    }
}
