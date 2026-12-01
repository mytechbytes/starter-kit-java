package com.mytechbytes.starterkit.files.dto;

/** A file's bytes and what they are. */
public record FileContent(String contentType, byte[] data) {
}
