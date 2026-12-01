package com.mytechbytes.starterkit.users.service;

/** Another account holds this email address or mobile number. */
public final class AddressTaken extends RuntimeException {

    private final boolean phone;

    AddressTaken(boolean phone) {
        super(phone ? "the number is in use" : "the address is in use");
        this.phone = phone;
    }

    public boolean phone() {
        return phone;
    }
}
