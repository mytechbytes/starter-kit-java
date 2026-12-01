package com.mytechbytes.starterkit.users.dto;

/** The part of a profile an administrator may change. The whole of it is sent. */
public record AccountEdit(String firstName, String lastName, String displayName, String designation, String company) {
}
