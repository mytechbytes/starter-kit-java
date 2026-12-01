package com.mytechbytes.starterkit.billing.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Who an invoice is from or to, as it was when the invoice was issued. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record Party(@JsonInclude(JsonInclude.Include.ALWAYS) String name, String contact, String email, String address,
        String taxId, String country, String state) {

    public static final Party NOBODY = new Party("", "", "", "", "", "", "");

    public Party {
        name = name == null ? "" : name;
        contact = contact == null ? "" : contact;
        email = email == null ? "" : email;
        address = address == null ? "" : address;
        taxId = taxId == null ? "" : taxId;
        country = country == null ? "" : country;
        state = state == null ? "" : state;
    }
}
