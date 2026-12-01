package com.mytechbytes.starterkit.auth.dto;

import java.time.Instant;

/** A document a person accepted, in which version, and when. */
public record ConsentView(String document, String version, Instant acceptedAt) {
}
