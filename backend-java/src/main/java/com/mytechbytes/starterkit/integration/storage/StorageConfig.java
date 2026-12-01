package com.mytechbytes.starterkit.integration.storage;

import java.nio.file.Path;
import java.time.Clock;

import com.mytechbytes.starterkit.config.Settings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Chooses the one {@link FileStore} the settings ask for. */
@Configuration(proxyBeanMethods = false)
class StorageConfig {

    @Bean
    FileStore fileStore(Settings settings, Clock clock) {
        var storage = settings.storage();
        return storage.s3() == null ? new LocalFileStore(Path.of(storage.path()))
                : new S3FileStore(storage.s3(), clock);
    }
}
