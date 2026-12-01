package com.mytechbytes.starterkit.search;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import org.springframework.stereotype.Component;

/** Finding pages and records. */
@Component
class SearchModule implements InstalledModule {

    @Override
    public String name() {
        return "search";
    }
}
