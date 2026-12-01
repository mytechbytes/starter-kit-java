package com.mytechbytes.starterkit.files.service;

import java.util.UUID;

import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.files.dto.FileContent;
import com.mytechbytes.starterkit.files.dto.FileRecord;
import com.mytechbytes.starterkit.rbac.service.RoleService;
import com.mytechbytes.starterkit.teams.service.TeamService;
import org.springframework.stereotype.Service;

/** Shows files to those who may see them. Others are told there is nothing there. */
@Service
public class FileViewer {

    private final FileService files;
    private final TeamService teams;
    private final RoleService roles;

    FileViewer(FileService files, TeamService teams, RoleService roles) {
        this.files = files;
        this.teams = teams;
        this.roles = roles;
    }

    /** A person's files are theirs, their team mates' and administrators'; a team's are its members'. */
    private boolean maySee(UUID viewer, FileRecord file) {
        if (file.teamId() != null) {
            return roles.teamPermissions(viewer, file.teamId()).contains("team:teams.team.read")
                    || roles.platformPermissions(viewer).contains("platform:teams.team.read");
        }
        return file.ownerUserId() != null && (file.ownerUserId().equals(viewer)
                || teams.shareTeam(viewer, file.ownerUserId())
                || roles.platformPermissions(viewer).contains("platform:users.user.read"));
    }

    public FileContent view(UUID viewer, UUID fileId) {
        return files.find(fileId).filter(file -> maySee(viewer, file)).flatMap(files::content)
                .orElseThrow(ApiException::notFound);
    }
}
