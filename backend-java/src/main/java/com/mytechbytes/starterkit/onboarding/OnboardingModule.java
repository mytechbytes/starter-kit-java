package com.mytechbytes.starterkit.onboarding;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import org.springframework.stereotype.Component;

/** The getting-started checklist. */
@Component
class OnboardingModule implements InstalledModule {

    @Override
    public String name() {
        return "onboarding";
    }
}
