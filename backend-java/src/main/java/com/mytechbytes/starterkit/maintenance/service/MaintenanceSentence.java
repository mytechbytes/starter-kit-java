package com.mytechbytes.starterkit.maintenance.service;

import com.mytechbytes.starterkit.common.text.Sentence;

/** What maintenance mode can say to a person; the Hindi is in the module's words. */
enum MaintenanceSentence implements Sentence {
    BEING_MAINTAINED("The application is being maintained. Nothing can be changed for now.");

    private final String english;

    MaintenanceSentence(String english) {
        this.english = english;
    }

    @Override
    public String english() {
        return english;
    }
}
