package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "io.huahill.jfoundry", importOptions = ImportOption.DoNotIncludeTests.class)
class FrameworkArchitectureSelfTest {

    private static final String STATE_MACHINE = "io.huahill.jfoundry.domain.statemachine..";
    private static final String WORKFLOW = "io.huahill.jfoundry.domain.workflow..";

    @ArchTest
    static final ArchRule primitivesMustNotDependOnCapabilities = noClasses()
            .that().resideInAPackage("io.huahill.jfoundry.domain..")
            .and().resideOutsideOfPackages(STATE_MACHINE, WORKFLOW)
            .should().dependOnClassesThat().resideInAnyPackage(STATE_MACHINE, WORKFLOW);

    @ArchTest
    static final ArchRule stateMachinesMustNotDependOnWorkflow = noClasses()
            .that().resideInAPackage(STATE_MACHINE)
            .should().dependOnClassesThat().resideInAPackage(WORKFLOW);

    @ArchTest
    static final ArchRule workflowMustBeCovered = noClasses()
            .that().resideInAPackage(WORKFLOW)
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.huahill.jfoundry.application..", "io.huahill.jfoundry.infrastructure..",
                    "org.springframework..", "jakarta.persistence..");

    @ArchTest
    static final ArchRule domain_must_not_depend_on_outer_layers =
            FrameworkModuleRules.domain_must_not_depend_on_outer_layers;

    @ArchTest
    static final ArchRule application_must_not_depend_on_outer_layers =
            FrameworkModuleRules.application_must_not_depend_on_outer_layers;

    @ArchTest
    static final ArchRule domain_packages_should_be_onion_domain_ring =
            FrameworkModuleRules.domain_packages_should_be_onion_domain_ring;

    @ArchTest
    static final ArchRule application_packages_should_be_onion_application_ring =
            FrameworkModuleRules.application_packages_should_be_onion_application_ring;

    @ArchTest
    static final ArchRule infrastructure_packages_should_be_onion_infrastructure_ring =
            FrameworkModuleRules.infrastructure_packages_should_be_onion_infrastructure_ring;

    @ArchTest
    static final ArchRule spring_autoconfigure_packages_should_not_be_onion_rings =
            FrameworkModuleRules.spring_autoconfigure_packages_should_not_be_onion_rings;

    @ArchTest
    static final ArchRule infrastructure_must_not_depend_on_spring_autoconfigure =
            FrameworkModuleRules.infrastructure_must_not_depend_on_spring_autoconfigure;

    @ArchTest
    static final ArchRule application_store_ports_should_be_in_application_ring =
            FrameworkModuleRules.application_store_ports_should_be_in_application_ring;

    @ArchTest
    static final ArchRule domain_event_dispatcher_should_be_in_application_ring =
            FrameworkModuleRules.domain_event_dispatcher_should_be_in_application_ring;

    @ArchTest
    static final ArchRule domain_event_context_should_be_in_application_ring =
            FrameworkModuleRules.domain_event_context_should_be_in_application_ring;

    @ArchTest
    static final ArchRule domain_event_outbox_recorder_should_be_in_application_ring =
            FrameworkModuleRules.domain_event_outbox_recorder_should_be_in_application_ring;

    @ArchTest
    static final ArchRule message_sender_should_be_in_application_ring =
            FrameworkModuleRules.message_sender_should_be_in_application_ring;

    @ArchTest
    static final ArchRule payload_serializer_should_be_in_application_ring =
            FrameworkModuleRules.payload_serializer_should_be_in_application_ring;

    @ArchTest
    static final ArchRule externalization_rules_should_not_be_in_messaging_package =
            FrameworkModuleRules.externalization_rules_should_not_be_in_messaging_package;

    @ArchTest
    static final ArchRule event_externalization_rules_should_be_in_application_ring =
            FrameworkModuleRules.event_externalization_rules_should_be_in_application_ring;

    @ArchTest
    static final ArchRule outbox_dispatcher_should_be_in_application_ring =
            FrameworkModuleRules.outbox_dispatcher_should_be_in_application_ring;

    @ArchTest
    static final ArchRule infrastructure_message_stores_should_be_in_infrastructure_ring =
            FrameworkModuleRules.infrastructure_message_stores_should_be_in_infrastructure_ring;

    @ArchTest
    static final ArchRule spring_application_event_dispatcher_should_be_in_infrastructure_ring =
            FrameworkModuleRules.spring_application_event_dispatcher_should_be_in_infrastructure_ring;

    @ArchTest
    static final ArchRule spring_event_dispatcher_should_not_be_in_messaging_package =
            FrameworkModuleRules.spring_event_dispatcher_should_not_be_in_messaging_package;

    @ArchTest
    static final ArchRule default_domain_event_outbox_recorder_should_be_in_application_ring =
            FrameworkModuleRules.default_domain_event_outbox_recorder_should_be_in_application_ring;

    @ArchTest
    static final ArchRule kafka_message_sender_should_be_in_infrastructure_ring =
            FrameworkModuleRules.kafka_message_sender_should_be_in_infrastructure_ring;

    @ArchTest
    static final ArchRule jackson_payload_serializer_should_be_in_infrastructure_ring =
            FrameworkModuleRules.jackson_payload_serializer_should_be_in_infrastructure_ring;

    @ArchTest
    static final ArchRule jdk_outbox_worker_should_be_in_application_ring =
            FrameworkModuleRules.jdk_outbox_worker_should_be_in_application_ring;

}
