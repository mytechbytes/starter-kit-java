package com.mytechbytes.starterkit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** The layers inside each module, and the walls between modules. */
@AnalyzeClasses(packages = "com.mytechbytes.starterkit", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule controllersGoThroughServices = noClasses().that().resideInAPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage("..repository..", "..entity..");

    @ArchTest
    static final ArchRule entitiesStayBehindTheServices = classes().that().resideInAPackage("..entity..")
            .should().onlyHaveDependentClassesThat().resideInAnyPackage("..entity..", "..repository..", "..service..");

    @ArchTest
    static final ArchRule servicesKnowNothingOfHttp = noClasses().that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.servlet..", "org.springframework.web..",
                    "org.springframework.http..", "..controller..");

    @ArchTest
    static final ArchRule repositoriesHoldNoRules = noClasses().that().resideInAPackage("..repository..")
            .should().dependOnClassesThat().resideInAnyPackage("..service..", "..controller..");

    @ArchTest
    static final ArchRule theCommonPartsUseNoModule = noClasses().that().resideInAPackage("..starterkit.common..")
            .should().dependOnClassesThat().resideInAnyPackage("..starterkit.audit..", "..starterkit.rbac..",
                    "..starterkit.monitoring..", "..starterkit.health..", "..starterkit.apidoc..", "..starterkit.auth..",
                    "..starterkit.users..", "..starterkit.teams..", "..starterkit.security..",
                    "..starterkit.notifications..", "..starterkit.admin..", "..starterkit.features..",
                    "..starterkit.translations..", "..starterkit.search..", "..starterkit.onboarding..",
                    "..starterkit.maintenance..", "..starterkit.announcements..", "..starterkit.integrations..",
                    "..starterkit.billing..");

    // One rule for each module's tables: another module asks its service.
    @ArchTest
    static final ArchRule auditKeepsItsTables = ownTables("audit");

    @ArchTest
    static final ArchRule rolesKeepTheirTables = ownTables("rbac");

    @ArchTest
    static final ArchRule accountsKeepTheirTables = ownTables("users");

    @ArchTest
    static final ArchRule teamsKeepTheirTables = ownTables("teams");

    @ArchTest
    static final ArchRule sessionsKeepTheirTables = ownTables("security");

    @ArchTest
    static final ArchRule signingInKeepsItsTables = ownTables("auth");

    @ArchTest
    static final ArchRule messagesKeepTheirTables = ownTables("notifications");

    @ArchTest
    static final ArchRule settingsKeepTheirTable = ownTables("admin");

    @ArchTest
    static final ArchRule flagsKeepTheirTable = ownTables("features");

    @ArchTest
    static final ArchRule wordingKeepsItsTables = ownTables("translations");

    @ArchTest
    static final ArchRule maintenanceKeepsItsTable = ownTables("maintenance");

    @ArchTest
    static final ArchRule announcementsKeepTheirTables = ownTables("announcements");

    @ArchTest
    static final ArchRule keysKeepTheirTable = ownTables("integrations.apikeys");

    @ArchTest
    static final ArchRule webhooksKeepTheirTables = ownTables("integrations.webhooks");

    @ArchTest
    static final ArchRule billingKeepsItsTables = ownTables("billing");

    private static ArchRule ownTables(String module) {
        var root = "com.mytechbytes.starterkit." + module;
        // A module the program is built without has none.
        return classes().that().resideInAnyPackage(root + ".entity..", root + ".repository..")
                .should().onlyHaveDependentClassesThat().resideInAPackage(root + "..")
                .allowEmptyShould(true);
    }
}
