package com.mytechbytes.starterkit.billing.controller;

import java.io.IOException;

import com.mytechbytes.starterkit.billing.service.OnlinePayments;
import com.mytechbytes.starterkit.common.access.OpenToAll;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where a payment provider posts its news. It is open to all, as the provider has no sign-in: what it posts is signed,
 * and read only if the signature holds. News of money is taken in whether or not billing is switched on.
 */
@RestController
class PaymentNewsController {

    private final OnlinePayments online;

    PaymentNewsController(OnlinePayments online) {
        this.online = online;
    }

    @OpenToAll
    @PostMapping("/api/v1/billing/{provider}/callback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void news(@PathVariable String provider, HttpServletRequest request) throws IOException {
        // Read as sent: the signature is over these very bytes. The request filters bound how many there can be.
        online.news(provider, request::getHeader, request.getInputStream().readAllBytes());
    }
}
