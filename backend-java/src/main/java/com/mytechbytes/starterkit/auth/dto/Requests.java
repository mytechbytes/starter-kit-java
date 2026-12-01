package com.mytechbytes.starterkit.auth.dto;

import tools.jackson.databind.JsonNode;

/** The bodies of the sign-in addresses. */
public final class Requests {

    private Requests() {
    }

    public record Login(String email, String password, boolean remember, boolean link, String captchaToken) {
    }

    public record Register(String firstName, String lastName, String email, String company, String jobTitle,
            String country, boolean acceptTerms, String password, String captchaToken) {

        public Details details() {
            return new Details(firstName, lastName, email, company, jobTitle, country, acceptTerms);
        }
    }

    public record Email(String email, String captchaToken) {
    }

    public record Token(String token) {
    }

    public record VerifyEmail(String token, String password, boolean remember) {
    }

    public record Reset(String token, String password) {
    }

    public record Code(String phone, String country, String captchaToken) {
    }

    /** Joining through an invitation. An address sent is passed over: the invitation says which it is. */
    public record Invited(String token, String firstName, String lastName, String email, String company, String jobTitle,
            String country, boolean acceptTerms, String password) {

        public Details details() {
            return new Details(firstName, lastName, "", company, jobTitle, country, acceptTerms);
        }
    }

    public record SecondStep(String code) {
    }

    /** The browser's answer to a question about a passkey. */
    public record PasskeyAnswer(String ceremony, JsonNode credential) {
    }

    public record Passkey(String ceremony, JsonNode credential, boolean remember, boolean link) {
    }

    public record VerifyCode(String phone, String country, String code, boolean remember, boolean link) {
    }
}
