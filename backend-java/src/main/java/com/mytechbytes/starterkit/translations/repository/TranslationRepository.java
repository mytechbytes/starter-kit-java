package com.mytechbytes.starterkit.translations.repository;

import java.util.List;
import java.util.Optional;

import com.mytechbytes.starterkit.translations.entity.Translation;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface TranslationRepository extends Repository<Translation, Translation.Name> {

    Optional<Translation> findById(Translation.Name name);

    Translation save(Translation translation);

    @Query("SELECT t FROM Translation t WHERE t.platform = :platform AND t.language = :language")
    List<Translation> of(@Param("platform") String platform, @Param("language") String language);

    /** The keys of a platform that have changed or added wording in any language. */
    @Query("SELECT DISTINCT t.key FROM Translation t WHERE t.platform = :platform")
    List<String> keys(@Param("platform") String platform);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Translation t WHERE t.platform = :platform AND t.language = :language AND t.key = :key")
    int delete(@Param("platform") String platform, @Param("language") String language, @Param("key") String key);

    /** Removes a key's wording in every language. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM Translation t WHERE t.platform = :platform AND t.key = :key")
    int deleteKey(@Param("platform") String platform, @Param("key") String key);
}
