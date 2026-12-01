package com.mytechbytes.starterkit.auth.service;

import org.springframework.stereotype.Service;

/**
 * Asks, for another module, what a sensitive change to one's account asks: that the person signed in is still at the
 * keyboard.
 */
@Service
public class Confirmation {

    private final Reauth reauth;

    Confirmation(Reauth reauth) {
        this.reauth = reauth;
    }

    public void require(String currentPassword) {
        reauth.proven(currentPassword);
    }
}
