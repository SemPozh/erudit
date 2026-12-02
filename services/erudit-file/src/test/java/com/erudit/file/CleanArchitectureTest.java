package com.erudit.file;

import com.tngtech.archunit.core.importer.*;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

class CleanArchitectureTest {
    @Test void dependenciesPointInward() {
        var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.erudit.file");
        noClasses().that().resideInAnyPackage("..domain..", "..application..").should().dependOnClassesThat()
                .resideInAnyPackage("org.springframework..", "java.sql..", "io.minio..", "..adapter..", "..config..", "..openapi..", "com.erudit.integration..").check(classes);
        noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat().resideInAPackage("..application..").check(classes);
        noClasses().that().resideInAPackage("..adapter.in..").should().dependOnClassesThat().resideInAPackage("..adapter.out..").check(classes);
        slices().matching("com.erudit.file.(*)..").should().beFreeOfCycles().check(classes);
    }
}
