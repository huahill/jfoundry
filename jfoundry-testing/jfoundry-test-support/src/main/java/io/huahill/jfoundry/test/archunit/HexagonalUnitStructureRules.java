package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.base.DescribedIterable;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaPackage;
import com.tngtech.archunit.core.domain.PackageMatchers;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ClassesTransformer;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvent;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.Priority;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.jmolecules.archunit.ArchitecturalUnits;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/// Unit-internal structure of Hexagonal units, one rule per concern.
/// <p>
/// jMolecules role rules only see types that carry a role. These rules read package locations
/// instead, so they also hold for services, models, and adapters without one. They serve projects
/// that choose port-only access with an explicit inbound vocabulary. Enable all of them with
/// {@link JFoundryRules#hexagonalUnitStructure(HexagonalUnitStructureOptions)}, or use one rule on
/// its own, for example to prove it with a counterexample.
/// <p>
/// Every rule takes each package annotated with jMolecules {@code @Hexagon} in the analyzed classes
/// as one unit, a nested unit on its own, and fails instead of passing when it finds nothing to
/// check. Analyze the unit root packages together with their {@code package-info}.
public final class HexagonalUnitStructureRules {

    private static final String HEXAGON = "org.jmolecules.architecture.hexagonal.Hexagon";
    private static final String APPLICATION = "org.jmolecules.architecture.hexagonal.Application";
    private static final String PRIMARY_ADAPTER = "org.jmolecules.architecture.hexagonal.PrimaryAdapter";
    private static final String READ_MODEL_PACKAGE_SUFFIX = ".view";
    private static final String FAILURE_PACKAGE_SUFFIX = ".failure";
    private static final String PACKAGE_INFO = "package-info";
    private static final String NO_UNIT_FOUND = "No @Hexagon unit was found in the analyzed classes, so this rule"
            + " protects nothing; analyze the unit root packages together with their package-info";
    private static final String INBOUND_PORT_VOCABULARY =
            String.join(", ", HexagonalConventionRules.INBOUND_PORT_PACKAGES);

    /// The driving side in both vocabularies of {@link HexagonalAdapterPackageConvention}.
    private static final PackageMatchers DRIVING_ADAPTER_PACKAGES =
            PackageMatchers.of("..adapter.in..", "..adapter.primary..");
    private static final PackageMatchers ADAPTER_PACKAGES = PackageMatchers.of("..adapter..", "..adapters..");
    private static final PackageMatchers DOMAIN_PACKAGES = PackageMatchers.of("..domain..");
    private static final PackageMatchers APPLICATION_PACKAGES =
            PackageMatchers.of("..application..", "..app..");
    private static final PackageMatchers INBOUND_PORT_PACKAGES =
            PackageMatchers.of(HexagonalConventionRules.INBOUND_PORT_PACKAGES);
    private static final PackageMatchers OUTBOUND_PORT_PACKAGES =
            PackageMatchers.of(HexagonalConventionRules.OUTBOUND_PORT_PACKAGES);

    private HexagonalUnitStructureRules() {
    }

    /// Driving adapters depend on a unit only through its inbound contract.
    /// <p>
    /// A driving adapter is a class in an {@code ..adapter.in..} or {@code ..adapter.primary..}
    /// package, or one that carries {@code @PrimaryAdapter} on itself or on one of its packages,
    /// wherever it lives. The inbound contract of a unit holds the types of its inbound port
    /// packages, everything they reach through contract packages, the read models in packages
    /// ending in {@code .view}, and the failure vocabulary of the packages ending in
    /// {@code .failure}. A read model that no inbound port reaches stays private.
    /// @return the rule
    public static ArchRule drivingAdaptersUseOnlyTheInboundContract() {
        return rule("driving adapters", "depend on a unit only through its inbound contract",
                "jMolecules role rules do not see types without a role, so only the inbound contract"
                        + " keeps application internals away from a driving adapter",
                HexagonalUnitStructureRules::checkDrivingAdapters);
    }

    /// Within the analyzed units, inbound contract types depend only on contract packages.
    /// This checks all direct dependencies, including implementation code and the fields of
    /// read models, even before a driving adapter consumes the contract.
    /// @return the rule
    public static ArchRule inboundContractStaysOutOfApplicationInternals() {
        return inboundContractStaysOutOfApplicationInternals(HexagonalUnitStructureOptions.builder().build());
    }

    /// Checks contract dependencies independently of driving adapter access.
    /// @param options the domain values a contract may name within its own unit
    /// @return the rule
    public static ArchRule inboundContractStaysOutOfApplicationInternals(HexagonalUnitStructureOptions options) {
        Set<String> values = options.inboundDomainValues();
        String requirement = "depend only on inbound contract packages within analyzed units";
        if (!values.isEmpty()) {
            requirement += " or explicitly shared domain values of the same unit";
        }
        return rule("inbound contract classes", requirement,
                "a driving adapter must be able to use a contract without naming domain or implementation types",
                (structure, events) -> checkInboundContract(structure, events, values));
    }

    /// Every application-core package declares the jMolecules {@code @Application} role.
    /// <p>
    /// Application-core packages lie under an {@code ..application..} or {@code ..app..} package of
    /// a unit and hold neither adapters, inbound contract, nor outbound ports. A role declared on a
    /// package does not reach its sub-packages, and a package that holds nothing but its
    /// {@code package-info} needs no role.
    /// @return the rule
    public static ArchRule applicationCorePackagesDeclareTheirRole() {
        return rule("application core packages", "declare the jMolecules Application role",
                "jMolecules role rules only see types that carry a role, and a role declared on a package"
                        + " does not reach its sub-packages",
                HexagonalUnitStructureRules::checkApplicationRoles);
    }

    /// No class of a unit depends on the composition root declared in the options.
    /// @param options the options naming the composition root
    /// @return the rule
    /// @throws NullPointerException if the options are null
    /// @throws IllegalStateException if the options declare no composition root
    public static ArchRule unitsMustNotDependOnTheCompositionRoot(HexagonalUnitStructureOptions options) {
        Objects.requireNonNull(options, "Hexagonal unit structure options must not be null.");
        if (options.compositionRootPackages().isEmpty()) {
            throw new IllegalStateException("This rule needs the composition root declared in the options.");
        }
        PackageMatchers compositionRoot = PackageMatchers.of(options.compositionRootPackages());
        return rule("classes of a unit", "not depend on the composition root " + options.compositionRootPackages(),
                "the composition root wires the units; a unit that reaches into it closes a wiring cycle",
                (structure, events) -> checkCompositionRoot(structure, compositionRoot, events));
    }

    /// Application services of a unit have at most the constructor parameter count declared in the
    /// options. Records, exceptions, compiler-generated classes, non-static member classes, and
    /// classes outside the application core are not measured.
    /// @param options the options naming the constructor width
    /// @return the rule
    /// @throws NullPointerException if the options are null
    public static ArchRule applicationServicesStayNarrow(HexagonalUnitStructureOptions options) {
        Objects.requireNonNull(options, "Hexagonal unit structure options must not be null.");
        int max = options.maxConstructorParameters();
        return rule("application services", "have at most " + max + " constructor parameters",
                "a service with more collaborators than that has usually taken over a whole flow",
                (structure, events) -> checkServiceWidth(structure, max, events));
    }

    /// Every rule, with the composition root rule only when the options declare one.
    static ArchRule all(HexagonalUnitStructureOptions options) {
        List<ArchRule> rules = new ArrayList<>();
        rules.add(drivingAdaptersUseOnlyTheInboundContract());
        rules.add(inboundContractStaysOutOfApplicationInternals(options));
        rules.add(applicationCorePackagesDeclareTheirRole());
        if (!options.compositionRootPackages().isEmpty()) {
            rules.add(unitsMustNotDependOnTheCompositionRoot(options));
        }
        rules.add(applicationServicesStayNarrow(options));
        return CompositeArchRule.of(rules);
    }

    private static ArchRule rule(String subject, String requirement, String reason, Check check) {
        ArchCondition<JavaClasses> condition = new ArchCondition<>(requirement) {
            @Override
            public void check(JavaClasses classes, ConditionEvents events) {
                check.verify(new UnitStructure(classes), events);
            }
        };
        return ArchRule.Factory.create(new WholeScope(subject), condition, Priority.MEDIUM).because(reason);
    }

    private static void checkDrivingAdapters(UnitStructure structure, ConditionEvents events) {
        if (!structure.hasUnits()) {
            events.add(violation(NO_UNIT_FOUND));
            return;
        }
        boolean adapterFound = false;
        Offenses offenses = new Offenses();
        for (JavaClass adapter : structure.classes) {
            if (!structure.isDrivingAdapter(adapter)) {
                continue;
            }
            adapterFound = true;
            for (Dependency dependency : adapter.getDirectDependenciesFromSelf()) {
                JavaClass target = targetOf(dependency);
                String unit = structure.unitOf(target);
                if (unit != null && !structure.isDrivingAdapter(target) && !structure.isFailurePackage(target)
                        && !structure.inboundContract(unit).contains(target.getName())) {
                    offenses.add("Driving adapter <" + adapter.getName() + "> depends on types of unit <" + unit
                            + "> outside its inbound contract", target.getName(), dependency.getDescription());
                }
            }
        }
        if (!adapterFound) {
            events.add(violation("No driving adapter was found in the analyzed classes: no class lives in"
                    + " ..adapter.in.. or ..adapter.primary.. or carries @PrimaryAdapter"));
        }
        if (structure.unitRoots().stream().allMatch(unit -> structure.inboundContract(unit).isEmpty())) {
            events.add(violation("No inbound contract was found inside a unit: no class lives in an inbound port"
                    + " package (" + INBOUND_PORT_VOCABULARY + ") or in a *.failure package"));
        }
        offenses.reportTo(events);
    }

    private static void checkInboundContract(UnitStructure structure, ConditionEvents events,
                                             Set<String> values) {
        if (!structure.hasUnits()) {
            events.add(violation(NO_UNIT_FOUND));
            return;
        }
        boolean contractClassFound = false;
        Offenses offenses = new Offenses();
        for (JavaClass type : structure.classes) {
            if (structure.unitOf(type) == null || !structure.isInboundContractPackage(type.getPackageName())) {
                continue;
            }
            contractClassFound = true;
            for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                JavaClass target = targetOf(dependency);
                if (structure.unitOf(target) != null && !structure.isInboundContractPackage(target.getPackageName())
                        && !(values.contains(target.getName()) && structure.isLocalDomainValue(type, target))) {
                    offenses.add("Inbound contract class <" + type.getName()
                                    + "> depends on types outside the inbound contract",
                            target.getName(), dependency.getDescription());
                }
            }
        }
        if (!contractClassFound) {
            events.add(violation("No inbound contract class was found inside a unit: no class lives in an inbound"
                    + " port package (" + INBOUND_PORT_VOCABULARY + "), in a *.view package, or in a"
                    + " *.failure package"));
        }
        offenses.reportTo(events);
    }

    private static void checkApplicationRoles(UnitStructure structure, ConditionEvents events) {
        if (!structure.hasUnits()) {
            events.add(violation(NO_UNIT_FOUND));
            return;
        }
        Map<String, JavaPackage> corePackages = new TreeMap<>();
        Map<String, JavaClass> packageInfos = new HashMap<>();
        Set<String> packagesWithTypes = new HashSet<>();
        for (JavaClass type : structure.classes) {
            String packageName = type.getPackageName();
            if (structure.unitOf(packageName) != null && structure.isApplicationCorePackage(packageName)) {
                corePackages.put(packageName, type.getPackage());
                if (PACKAGE_INFO.equals(type.getSimpleName())) {
                    packageInfos.put(packageName, type);
                } else {
                    packagesWithTypes.add(packageName);
                }
            }
        }
        if (packagesWithTypes.isEmpty()) {
            events.add(violation("No application core package with classes was found inside a unit: none lies"
                    + " under ..application.. or ..app.. outside adapter, inbound contract, and outbound"
                    + " port packages"));
        }
        // A package that holds nothing but its package-info has no type the role rules could miss.
        corePackages.forEach((packageName, javaPackage) -> {
            if (!packagesWithTypes.contains(packageName) || declaresApplication(javaPackage)) {
                return;
            }
            JavaClass packageInfo = packageInfos.get(packageName);
            String where = packageInfo == null
                    ? " and has no package-info"
                    : " in " + packageInfo.getSourceCodeLocation();
            events.add(violation("Package <" + packageName + "> holds application core code of unit <"
                    + structure.unitOf(packageName) + "> but does not declare @Application" + where));
        });
    }

    private static void checkCompositionRoot(UnitStructure structure, PackageMatchers compositionRoot,
            ConditionEvents events) {
        if (!structure.hasUnits()) {
            events.add(violation(NO_UNIT_FOUND));
            return;
        }
        Offenses offenses = new Offenses();
        for (JavaClass type : structure.classes) {
            String unit = structure.unitOf(type);
            if (unit == null) {
                continue;
            }
            for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                JavaClass target = targetOf(dependency);
                if (compositionRoot.test(target.getPackageName())) {
                    offenses.add("Class <" + type.getName() + "> of unit <" + unit
                            + "> depends on the composition root", target.getName(), dependency.getDescription());
                }
            }
        }
        offenses.reportTo(events);
    }

    private static void checkServiceWidth(UnitStructure structure, int max, ConditionEvents events) {
        if (!structure.hasUnits()) {
            events.add(violation(NO_UNIT_FOUND));
            return;
        }
        boolean serviceFound = false;
        for (JavaClass type : structure.classes) {
            if (structure.unitOf(type) == null || !structure.isApplicationCorePackage(type.getPackageName())
                    || !isService(type)) {
                continue;
            }
            serviceFound = true;
            int width = type.getConstructors().stream()
                    .mapToInt(constructor -> constructor.getRawParameterTypes().size())
                    .max().orElse(0);
            if (width > max) {
                events.add(SimpleConditionEvent.violated(type, "Application service <" + type.getName()
                        + "> of unit <" + structure.unitOf(type) + "> has a constructor with " + width
                        + " parameters in " + type.getSourceCodeLocation()));
            }
        }
        if (!serviceFound) {
            events.add(violation("No application service was found inside a unit: no concrete class that is not"
                    + " a record, an exception, or compiler-generated lives in an application core package"));
        }
    }

    private static JavaClass targetOf(Dependency dependency) {
        return dependency.getTargetClass().getBaseComponentType();
    }

    private static ConditionEvent violation(String message) {
        return SimpleConditionEvent.violated(message, message);
    }

    /// A package declares the role itself, directly or through an annotation type that carries it.
    private static boolean declaresApplication(JavaPackage javaPackage) {
        for (JavaAnnotation<JavaPackage> annotation : javaPackage.getAnnotations()) {
            JavaClass type = annotation.getRawType();
            if (type.getName().equals(APPLICATION) || type.isMetaAnnotatedWith(APPLICATION)) {
                return true;
            }
        }
        return false;
    }

    /// A concrete class of the application core that receives its collaborators through a constructor.
    /// Models, exceptions, and compiler-generated or enclosing-bound classes are not measured.
    private static boolean isService(JavaClass type) {
        return !PACKAGE_INFO.equals(type.getSimpleName())
                && !type.isInterface() && !type.isEnum() && !type.isAnnotation()
                && !type.isRecord() && !type.isAssignableTo(Throwable.class)
                && !type.isAnonymousClass() && !type.isLocalClass() && !type.isInnerClass()
                && !type.getConstructors().isEmpty();
    }

    /// One check over the analyzed classes.
    @FunctionalInterface
    private interface Check {

        void verify(UnitStructure structure, ConditionEvents events);
    }

    /// Dependencies a rule rejects, reported as one line per dependent class: a class that reaches
    /// one forbidden type through its constructor, a field, and a call has one problem, not three.
    private static final class Offenses {

        private final Map<String, Map<String, TreeSet<String>>> dependenciesBySubject = new TreeMap<>();

        void add(String subject, String target, String dependency) {
            dependenciesBySubject.computeIfAbsent(subject, key -> new TreeMap<>())
                    .computeIfAbsent(target, key -> new TreeSet<>()).add(dependency);
        }

        void reportTo(ConditionEvents events) {
            dependenciesBySubject.forEach((subject, targets) -> events.add(violation(subject
                    + targets.entrySet().stream()
                            .map(entry -> " <" + entry.getKey() + "> via " + located(entry.getValue()))
                            .collect(Collectors.joining(";", ":", "")))));
        }

        /// The dependency with a source line, so that the report points into the code.
        private static String located(TreeSet<String> dependencies) {
            return dependencies.stream().filter(dependency -> !dependency.endsWith(":0)"))
                    .findFirst().orElse(dependencies.first());
        }
    }

    /// Passes the analyzed classes to the condition as one set: the units are only known once
    /// every class is seen.
    private static final class WholeScope implements ClassesTransformer<JavaClasses> {

        private final String description;

        WholeScope(String description) {
            this.description = description;
        }

        @Override
        public DescribedIterable<JavaClasses> transform(JavaClasses classes) {
            return DescribedIterable.From.iterable(List.of(classes), description);
        }

        @Override
        public ClassesTransformer<JavaClasses> that(DescribedPredicate<? super JavaClasses> predicate) {
            return this;
        }

        @Override
        public ClassesTransformer<JavaClasses> as(String description) {
            return this;
        }

        @Override
        public String getDescription() {
            return description;
        }
    }

    /// The Hexagonal units of one evaluation and the classification derived from their packages.
    private static final class UnitStructure {

        private final JavaClasses classes;

        /// Unit root packages, shortest first, so that the innermost unit wins.
        private final List<String> unitRoots = new ArrayList<>();
        private final Map<String, Set<String>> inboundContracts = new HashMap<>();

        UnitStructure(JavaClasses classes) {
            this.classes = classes;
            Set<String> roots = new HashSet<>();
            for (ArchitecturalUnits.ArchitecturalUnit unit : ArchitecturalUnits.of(classes)) {
                if (unit.getPackage().isAnnotatedWith(HEXAGON)) {
                    roots.add(unit.getPackage().getName());
                }
            }
            roots.stream().sorted(Comparator.comparingInt(String::length)).forEach(unitRoots::add);
        }

        boolean hasUnits() {
            return !unitRoots.isEmpty();
        }

        List<String> unitRoots() {
            return unitRoots;
        }

        /// The root package of the innermost unit the class lies in, or {@code null} outside every unit.
        String unitOf(JavaClass type) {
            return unitOf(type.getPackageName());
        }

        String unitOf(String packageName) {
            String owner = null;
            for (String root : unitRoots) {
                if (packageName.equals(root) || packageName.startsWith(root + ".")) {
                    owner = root;
                }
            }
            return owner;
        }

        /// A class in a driving adapter package or carrying the Primary Adapter role, wherever it lives.
        boolean isDrivingAdapter(JavaClass type) {
            return DRIVING_ADAPTER_PACKAGES.test(type.getPackageName())
                    || HexagonalConventionRules.hasAnnotationInClassOrPackage(type, PRIMARY_ADAPTER);
        }

        /// A type of a failure vocabulary package, checked by name so that it also holds when only
        /// part of a unit is analyzed. The package is admitted as a whole: a driving adapter also
        /// names the failure supertypes it classifies by, and a class's supertypes are not part of
        /// what its ports declare.
        boolean isFailurePackage(JavaClass type) {
            return isInboundContractPackage(type.getPackageName())
                    && type.getPackageName().endsWith(FAILURE_PACKAGE_SUFFIX);
        }

        boolean isLocalDomainValue(JavaClass source, JavaClass target) {
            String unit = unitOf(source);
            String name = target.getPackageName();
            return unit.equals(unitOf(target)) && !name.equals(unit)
                    && DOMAIN_PACKAGES.test(name.substring(unit.length() + 1))
                    && !ADAPTER_PACKAGES.test(name) && !OUTBOUND_PORT_PACKAGES.test(name);
        }

        /// Inbound ports with their models, read models, and the failure vocabulary.
        boolean isInboundContractPackage(String packageName) {
            String unit = unitOf(packageName);
            // A .view or .failure suffix cannot turn a domain or outbound type into an inbound model.
            return unit != null && !packageName.equals(unit)
                    && !DOMAIN_PACKAGES.test(packageName.substring(unit.length() + 1))
                    && !ADAPTER_PACKAGES.test(packageName)
                    && !OUTBOUND_PORT_PACKAGES.test(packageName)
                    && (INBOUND_PORT_PACKAGES.test(packageName)
                            || packageName.endsWith(READ_MODEL_PACKAGE_SUFFIX)
                            || packageName.endsWith(FAILURE_PACKAGE_SUFFIX));
        }

        /// A package of the application layer that holds neither adapters nor inbound contract nor
        /// outbound ports.
        boolean isApplicationCorePackage(String packageName) {
            return APPLICATION_PACKAGES.test(packageName)
                    && !ADAPTER_PACKAGES.test(packageName)
                    && !isInboundContractPackage(packageName)
                    && !OUTBOUND_PORT_PACKAGES.test(packageName);
        }

        /// What a driving adapter may depend on inside the unit: the failure vocabulary, the inbound
        /// ports, and everything the ports reach through contract packages.
        Set<String> inboundContract(String unit) {
            return inboundContracts.computeIfAbsent(unit, this::inboundContractOf);
        }

        private Set<String> inboundContractOf(String unit) {
            Set<String> contract = new HashSet<>();
            Deque<JavaClass> pending = new ArrayDeque<>();
            for (JavaClass type : classes) {
                if (!unit.equals(unitOf(type)) || !isInboundContractPackage(type.getPackageName())) {
                    continue;
                }
                if (type.getPackageName().endsWith(FAILURE_PACKAGE_SUFFIX)) {
                    contract.add(type.getName());
                } else if (INBOUND_PORT_PACKAGES.test(type.getPackageName())) {
                    pending.add(type);
                }
            }
            while (!pending.isEmpty()) {
                JavaClass type = pending.poll();
                if (!contract.add(type.getName())) {
                    continue;
                }
                for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                    JavaClass target = targetOf(dependency);
                    if (unit.equals(unitOf(target)) && isInboundContractPackage(target.getPackageName())) {
                        pending.add(target);
                    }
                }
            }
            return contract;
        }
    }
}
