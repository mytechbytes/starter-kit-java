package com.mytechbytes.starterkit.common.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A program with an API key may call this address, if the key holds what its rule asks. Every other address refuses a
 * key, whatever it holds: an address added to the application is closed to keys until it says otherwise.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface OpenToKeys {
}
