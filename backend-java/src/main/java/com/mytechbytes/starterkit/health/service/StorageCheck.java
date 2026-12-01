package com.mytechbytes.starterkit.health.service;

import com.mytechbytes.starterkit.integration.storage.FileStore;
import org.springframework.stereotype.Component;

@Component
class StorageCheck implements HealthCheck {

    private final FileStore files;

    StorageCheck(FileStore files) {
        this.files = files;
    }

    @Override
    public String name() {
        return "storage";
    }

    @Override
    public void check() throws Exception {
        files.check();
    }
}
