package com.mytechbytes.starterkit.announcements.service;

import com.mytechbytes.starterkit.common.text.Sentence;

/** What announcements can say to a person; the Hindi is in the module's words. */
enum AnnouncementSentence implements Sentence {
    CHOOSE_LEVEL("Choose one of: info, warning."),
    TITLE("Enter a title of at most 120 characters."),
    BODY("Enter a text of at most 1,000 characters."),
    END_AFTER_START("The end must come after the start.");

    private final String english;

    AnnouncementSentence(String english) {
        this.english = english;
    }

    @Override
    public String english() {
        return english;
    }
}
