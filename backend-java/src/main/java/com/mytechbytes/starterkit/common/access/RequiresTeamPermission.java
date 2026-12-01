package com.mytechbytes.starterkit.common.access;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * This address names a team as {teamId} and asks for a permission in it, such as "team:teams.team.read". Someone who is
 * not an active member is told there is nothing there; a member without the permission is refused.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresTeamPermission {

    String value();
}
