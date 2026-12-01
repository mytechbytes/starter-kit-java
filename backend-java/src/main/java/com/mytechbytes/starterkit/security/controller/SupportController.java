package com.mytechbytes.starterkit.security.controller;

import com.mytechbytes.starterkit.common.access.OpenToAll;
import com.mytechbytes.starterkit.security.service.SupportSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SupportController {

    private final SupportSessions views;
    private final SessionCookies cookies;

    SupportController(SupportSessions views, SessionCookies cookies) {
        this.views = views;
        this.cookies = cookies;
    }

    // Ending a view works however it stands, ended already included, and asks nothing about who is looking.
    @OpenToAll
    @PostMapping("/api/v1/support/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void end(HttpServletRequest request, HttpServletResponse response) {
        cookies.clearSupport(response);
        views.end(cookies.support(request));
    }
}
