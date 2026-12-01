package com.mytechbytes.starterkit.rbac.repository;

import java.util.UUID;

import com.mytechbytes.starterkit.rbac.entity.TeamMemberRole;
import org.springframework.data.repository.Repository;

public interface TeamMemberRoleRepository extends Repository<TeamMemberRole, UUID> {

    TeamMemberRole save(TeamMemberRole role);
}
