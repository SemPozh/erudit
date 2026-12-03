package com.erudit.file;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class CleanArchitectureTest {
    @Test void useCasesAndDomainDependOnlyOnPortsAndJava() {
        var classes=new ClassFileImporter().importPackages("com.erudit.file");
        noClasses().that().resideInAnyPackage("..domain..","..application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..","io.minio..",
                        "..adapter..","..openapi..","com.erudit.integration..").check(classes);
    }
}
