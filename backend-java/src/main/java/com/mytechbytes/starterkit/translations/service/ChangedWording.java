package com.mytechbytes.starterkit.translations.service;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.common.text.Wording;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Gives the server's own messages the wording administrators chose. */
@Component
class ChangedWording implements Wording {

    // Asked for when first needed: what words a refusal must not wait for the whole application to be put together.
    private final ObjectProvider<Translations> translations;

    ChangedWording(ObjectProvider<Translations> translations) {
        this.translations = translations;
    }

    @Override
    public Optional<String> changed(String language, String english) {
        return Optional.ofNullable(translations.getObject().serverChanges(language).get(english));
    }

    @Override
    public List<String> offered() {
        return translations.getObject().offeredCodes();
    }
}
