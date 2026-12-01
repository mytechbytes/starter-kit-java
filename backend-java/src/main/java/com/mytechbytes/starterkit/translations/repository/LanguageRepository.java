package com.mytechbytes.starterkit.translations.repository;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.translations.entity.LanguageEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface LanguageRepository extends Repository<LanguageEntity, String> {

    @Query("SELECT l FROM LanguageEntity l ORDER BY CASE WHEN l.code = 'en' THEN 0 ELSE 1 END, l.name, l.code")
    List<LanguageEntity> all();

    Optional<LanguageEntity> findById(String code);

    LanguageEntity saveAndFlush(LanguageEntity language);
}
