package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.mytechbytes.starterkit.common.modules.InstalledModule;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;

/**
 * The rule that keeps the optional modules removable (docs/MODULES.md): the core never names one, and one uses
 * another only if it says so.
 */
@AnalyzeClasses(packages = "com.mytechbytes.starterkit", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleBoundaryTest {

    private static final String ROOT = "com.mytechbytes.starterkit.";

    /** The other modules a module uses, by its name. None needs another today. */
    private static final Map<String, Set<String>> NEEDS = Map.of();

    /**
     * The classes that use a module though they are not part of it. The list only gets shorter: a class that no longer
     * does must be taken off.
     */
    private static final Set<String> STILL_NAMING = Set.of();

    /** The package under the root that a class is in, which names the module it belongs to, if it belongs to one. */
    private static String areaOf(JavaClass type) {
        var name = type.getPackageName() + ".";
        return name.startsWith(ROOT) && name.length() > ROOT.length()
                ? name.substring(ROOT.length(), name.indexOf('.', ROOT.length())) : "";
    }

    @ArchTest
    static void nothingNamesAModuleThatShouldNot(JavaClasses classes) {
        // A package is an optional module if a class in it says it is installed.
        var modules = classes.stream()
                .filter(type -> !type.isInterface() && type.isAssignableTo(InstalledModule.class))
                .map(ModuleBoundaryTest::areaOf).collect(Collectors.toSet());
        var naming = new TreeSet<String>();
        for (var type : classes) {
            var from = areaOf(type);
            for (var dependency : type.getDirectDependenciesFromSelf()) {
                var to = areaOf(dependency.getTargetClass());
                var allowed = !modules.contains(to) || to.equals(from)
                        || NEEDS.getOrDefault(from, Set.of()).contains(to);
                if (!allowed) {
                    // The class that holds an inner one answers for it.
                    var outer = type.getName().replaceAll("\\$.*", "");
                    naming.add(outer.substring(ROOT.length()));
                }
            }
        }
        assertThat(naming).as("classes using a module they should not: give the core a place for it to plug into")
                .isEqualTo(new TreeSet<>(STILL_NAMING));
    }
}
