package com.mytechbytes.starterkit.files.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mytechbytes.starterkit.files.entity.StoredFile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface StoredFileRepository extends Repository<StoredFile, UUID> {

    StoredFile saveAndFlush(StoredFile file);

    Optional<StoredFile> findById(UUID id);

    void delete(StoredFile file);

    /** Every file's key and size, in the order of the keys, a page at a time. */
    @Query(nativeQuery = true, value = """
            SELECT storage_key, size_bytes FROM files WHERE storage_key > :after ORDER BY storage_key LIMIT :most""")
    List<Object[]> storedAfter(@Param("after") String after, @Param("most") int most);

    /** The bytes a team's files take, but for one. */
    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value = """
            SELECT COALESCE(sum(size_bytes), 0) FROM files WHERE team_id = :teamId AND id <> :except""")
    long bytesOfTeam(@org.springframework.data.repository.query.Param("teamId") java.util.UUID teamId,
            @org.springframework.data.repository.query.Param("except") java.util.UUID except);
}
