package com.mytechbytes.starterkit.notifications.dto;

import java.util.Locale;

/** The way a message travels. */
public enum Channel {
    IN_APP, EMAIL, SMS, PUSH;

    public String stored() {
        return name().toLowerCase(Locale.ROOT);
    }
}
