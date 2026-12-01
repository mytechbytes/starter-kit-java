package com.mytechbytes.starterkit.monitoring.dto;

/**
 * A fault a browser tells of. {@code kind} is the error's name, such as "TypeError"; {@code page} the path of the page,
 * without what follows "?" or "#".
 */
public record BrowserFaultRequest(String kind, String message, String stack, String page) {
}
