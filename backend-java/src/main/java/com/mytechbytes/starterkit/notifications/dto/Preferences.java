package com.mytechbytes.starterkit.notifications.dto;

import java.util.List;

/** What a person has chosen to receive: for each category, a box for each channel its news goes by. */
public record Preferences(List<Category> categories) {

    public record Category(String key, String label, String description, List<Choice> channels) {
    }

    /** locked cannot be changed; unavailable cannot be used now. */
    public record Choice(String channel, boolean enabled, boolean locked, boolean unavailable) {
    }
}
