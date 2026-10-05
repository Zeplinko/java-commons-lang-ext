package org.zeplinko.commons.lang.ext.util.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.*;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ValidatorTest {

    private static final int CONCURRENT_VALIDATIONS_PER_INPUT = 20;

    // P001: builder(Class<T>).

    @Test
    void givenPersonClassWhenBuildingValidatorThenCreatesTypedValidator() {
        Validator<Person> validator = Validator.builder(Person.class).build();

        assertNotNull(validator);
        assertTrue(validator.validate(new Person()).isEmpty());
    }

    @Test
    void givenNullClassTokenWhenCreatingBuilderThenRejectsConfiguration() {
        assertThrows(RuntimeException.class, () -> Validator.<Person>builder(null).build());
    }

    // P157: public builder interfaces, private object implementation and self().

    @Test
    void whenInspectingBuilderContractsThenExposesPublicInterfacesWithFieldSelectionOnlyOnTheObjectFacade() {
        for (
            Class<?> contract : Arrays.asList(
                    Validator.NodeBuilder.class,
                    Validator.FieldSelection.class,
                    Validator.Builder.class
            )
        ) {
            assertTrue(contract.isInterface(), contract.getName());
            assertTrue(Modifier.isPublic(contract.getModifiers()), contract.getName());
            assertSame(Validator.class, contract.getEnclosingClass());
        }
        assertTrue(Validator.NodeBuilder.class.isAssignableFrom(Validator.FieldSelection.class));
        assertTrue(Validator.NodeBuilder.class.isAssignableFrom(Validator.Builder.class));
        assertTrue(Validator.FieldSelection.class.isAssignableFrom(Validator.Builder.class));

        for (Class<?> commonType : Arrays.asList(Validator.NodeBuilder.class, Validator.AbstractNodeBuilder.class)) {
            for (Method method : commonType.getMethods()) {
                assertFalse(
                        Arrays.asList("field", "self", "newScope", "getConditions", "getEngine")
                                .contains(method.getName()),
                        method.toGenericString()
                );
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nodeBuilderFluentSignatures")
    void givenCommonFluentMethodWhenInspectingTheObjectFacadeThenInheritsItsPublicSelfTypeFromNodeBuilder(
            String description,
            String name,
            Class<?>[] parameters
    ) throws NoSuchMethodException {
        Method method = Validator.Builder.class.getMethod(name, parameters);

        assertSame(Validator.NodeBuilder.class, method.getDeclaringClass(), description);
        assertSame(Validator.NodeBuilder.class, method.getReturnType(), description);
        assertEquals(Validator.NodeBuilder.class.getTypeParameters()[1], method.getGenericReturnType(), description);
        assertTrue(Modifier.isPublic(method.getModifiers()), description);
    }

    @Test
    void whenInspectingFieldAndBuildMethodsThenKeepsParentSelfTypeAndTypedValidatorReturn()
            throws NoSuchMethodException {
        Method field = Validator.Builder.class.getMethod("field", String.class, Function.class, Consumer.class);
        Method build = Validator.Builder.class.getMethod("build");

        assertSame(Validator.FieldSelection.class, field.getDeclaringClass());
        assertSame(Validator.FieldSelection.class, field.getReturnType());
        assertEquals(Validator.FieldSelection.class.getTypeParameters()[1], field.getGenericReturnType());
        assertSame(Validator.NodeBuilder.class, build.getDeclaringClass());
        assertSame(Validator.class, build.getReturnType());
        ParameterizedType validatorType = (ParameterizedType) build.getGenericReturnType();
        assertArrayEquals(
                new Type[] { Validator.NodeBuilder.class.getTypeParameters()[0] },
                validatorType.getActualTypeArguments()
        );
    }

    @Test
    void whenInspectingTheSharedBaseThenKeepsItPackageVisibleAndSelfProtectedAbstractWithAPublicInterfaceBound()
            throws NoSuchMethodException {
        Class<?> base = Validator.AbstractNodeBuilder.class;
        int visibility = Modifier.PUBLIC | Modifier.PROTECTED | Modifier.PRIVATE;
        assertEquals(0, base.getModifiers() & visibility);
        assertTrue(Modifier.isAbstract(base.getModifiers()));
        assertTrue(Modifier.isStatic(base.getModifiers()));
        assertTrue(Validator.NodeBuilder.class.isAssignableFrom(base));

        Method self = base.getDeclaredMethod("self");
        assertTrue(Modifier.isProtected(self.getModifiers()));
        assertTrue(Modifier.isAbstract(self.getModifiers()));
        assertSame(Validator.NodeBuilder.class, self.getReturnType());
        assertEquals(base.getTypeParameters()[1], self.getGenericReturnType());

        for (Class<?> type : Arrays.asList(Validator.NodeBuilder.class, base)) {
            ParameterizedType bound = (ParameterizedType) type.getTypeParameters()[1].getBounds()[0];
            assertSame(Validator.NodeBuilder.class, bound.getRawType());
            assertArrayEquals(type.getTypeParameters(), bound.getActualTypeArguments());
        }
    }

    @Test
    void givenRootFieldGuardAndOptionBuildersWhenInvokingSelfThenReturnsEachOriginalPrivateFinalObjectFacade()
            throws ReflectiveOperationException {
        List<Validator.NodeBuilder<?, ?>> scopes = new ArrayList<>();
        Validator.Builder<Person> root = Validator.builder(Person.class);
        scopes.add(root);
        root.field("name", Person::getName, child -> {
            scopes.add(child);
            child.rule(value -> true);
        }).onlyIf(person -> true, guarded -> {
            scopes.add(guarded);
            guarded.notNull();
        }).anyOf(options -> options.option(option -> {
            scopes.add(option);
            option.rule(person -> true);
        }));

        assertEquals(4, scopes.size());
        Method self = Validator.AbstractNodeBuilder.class.getDeclaredMethod("self");
        self.setAccessible(true);
        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Validator.NodeBuilder<?, ?> scope : scopes) {
            assertSame(root.getClass(), scope.getClass());
            assertTrue(Modifier.isPrivate(scope.getClass().getModifiers()));
            assertTrue(Modifier.isFinal(scope.getClass().getModifiers()));
            assertSame(Validator.AbstractNodeBuilder.class, scope.getClass().getSuperclass());
            assertTrue(distinct.add(scope), "Each configuration scope must have its own builder");
            assertSame(scope, self.invoke(scope));
        }

        Validator<Person> first = root.build();
        Validator<Person> second = root.build();
        assertTrue(first.validate(new Person()).isEmpty());
        assertTrue(second.validate(new Person()).isEmpty());
        assertEquals(4, scopes.size(), "Building and validating must not recreate configuration scopes");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("objectBuilderFluentOperations")
    void givenObjectBuilderWhenCallingAFluentOperationThenReturnsTheSameTypedParentFacade(
            String description,
            Function<Validator.Builder<Person>, Validator.Builder<Person>> operation
    ) {
        Validator.Builder<Person> builder = Validator.builder(Person.class);

        Validator.Builder<Person> returned = operation.apply(builder);

        assertSame(builder, returned, description);
        assertSame(builder, returned.field("name", Person::getName, name -> name.notNull()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validBuilderInterfaceClients")
    void givenTypeSafeBuilderClientWhenCompilingOnJava8ThenPreservesFluentTypesPecsAndInternalSelfAccess(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, true, description);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBuilderInterfaceClients")
    void givenInvalidBuilderClientWhenCompilingOnJava8ThenRejectsWrongTypesAndHiddenImplementationAccess(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> nodeBuilderFluentSignatures() {
        return Stream.of(
                Arguments.of("rule(predicate)", "rule", new Class<?>[] { Predicate.class }),
                Arguments.of("rule(code, predicate)", "rule", new Class<?>[] { String.class, Predicate.class }),
                Arguments.of(
                        "rule(code, message, predicate)",
                        "rule",
                        new Class<?>[] { String.class, String.class, Predicate.class }
                ),
                Arguments.of("notNull()", "notNull", new Class<?>[0]),
                Arguments.of("notNull(code)", "notNull", new Class<?>[] { String.class }),
                Arguments.of("notNull(code, message)", "notNull", new Class<?>[] { String.class, String.class }),
                Arguments.of("include(validator)", "include", new Class<?>[] { Validator.class }),
                Arguments.of("onlyIf(condition, rules)", "onlyIf", new Class<?>[] { Predicate.class, Consumer.class }),
                Arguments.of("custom(callback)", "custom", new Class<?>[] { BiConsumer.class }),
                Arguments.of("anyOf(alternatives)", "anyOf", new Class<?>[] { Consumer.class }),
                Arguments.of("anyOf(code, alternatives)", "anyOf", new Class<?>[] { String.class, Consumer.class }),
                Arguments.of(
                        "anyOf(code, message, alternatives)",
                        "anyOf",
                        new Class<?>[] { String.class, String.class, Consumer.class }
                )
        );
    }

    private static Stream<Arguments> objectBuilderFluentOperations() {
        List<Arguments> cases = new ArrayList<>();
        addObjectBuilderOperation(cases, "rule(predicate)", builder -> builder.rule(person -> true));
        addObjectBuilderOperation(cases, "rule(code, predicate)", builder -> builder.rule("valid", person -> true));
        addObjectBuilderOperation(
                cases,
                "rule(code, message, predicate)",
                builder -> builder.rule("valid", "Valid", person -> true)
        );
        addObjectBuilderOperation(cases, "notNull()", Validator.Builder::notNull);
        addObjectBuilderOperation(cases, "notNull(code)", builder -> builder.notNull("required"));
        addObjectBuilderOperation(cases, "notNull(code, message)", builder -> builder.notNull("required", "Required"));
        addObjectBuilderOperation(
                cases,
                "include(validator)",
                builder -> builder.include(Validator.builder(Object.class).build())
        );
        addObjectBuilderOperation(
                cases,
                "onlyIf(condition, rules)",
                builder -> builder.onlyIf(person -> true, child -> {
                })
        );
        addObjectBuilderOperation(cases, "custom(callback)", builder -> builder.custom((person, errors) -> {
        }));
        addObjectBuilderOperation(
                cases,
                "anyOf(alternatives)",
                builder -> builder.anyOf(options -> options.option(child -> {
                }))
        );
        addObjectBuilderOperation(
                cases,
                "anyOf(code, alternatives)",
                builder -> builder.anyOf("choice", options -> options.option(child -> {
                }))
        );
        addObjectBuilderOperation(
                cases,
                "anyOf(code, message, alternatives)",
                builder -> builder.anyOf("choice", "Choose", options -> options.option(child -> {
                }))
        );
        addObjectBuilderOperation(
                cases,
                "field(name, extractor, rules)",
                builder -> builder.field("age", Person::getAge, age -> {
                })
        );
        return cases.stream();
    }

    private static void addObjectBuilderOperation(
            List<Arguments> cases,
            String description,
            Function<Validator.Builder<Person>, Validator.Builder<Person>> operation
    ) {
        cases.add(Arguments.of(description, operation));
    }

    private static Stream<Arguments> validBuilderInterfaceClients() {
        String concreteClient = builderInterfaceClientSource(
                "static void configure() {\n"
                        + "  Function<Class<Person>, Validator.Builder<Person>> factory = Validator::builder;\n"
                        + "  Validator.Builder<Person> builder = factory.apply(Person.class);\n"
                        + "  Validator.NodeBuilder<Person, Validator.Builder<Person>> node = builder;\n"
                        + "  Validator.FieldSelection<Person, Validator.Builder<Person>> fields = builder;\n"
                        + "  Predicate<Object> predicate = Objects::nonNull;\n"
                        + "  Consumer<Object> scope = ignored -> {};\n"
                        + "  BiConsumer<Object, Object> custom = (value, errors) -> {};\n"
                        + "  Validator<Object> shared = Validator.builder(Object.class).build();\n"
                        + "  Consumer<Predicate<? super Person>> register = builder::rule;\n"
                        + "  register.accept(predicate);\n"
                        + "  Validator.Builder<Person> chained = node.rule(predicate).rule(\"code\", predicate)\n"
                        + "      .rule(\"code\", \"Message\", predicate).notNull().notNull(\"required\")\n"
                        + "      .notNull(\"required\", \"Required\").include(shared).custom(custom)\n"
                        + "      .onlyIf(predicate, scope).anyOf(options -> options.option(scope))\n"
                        + "      .anyOf(\"choice\", options -> options.option(scope))\n"
                        + "      .anyOf(\"choice\", \"Choose\", options -> options.option(scope));\n"
                        + "  Function<Object, String> extractor = Object::toString;\n"
                        + "  Consumer<Validator.Builder<CharSequence>> child = rules -> rules.rule(value -> value.length() > 0);\n"
                        + "  Validator.Builder<Person> selected = fields.<CharSequence>field(\"text\", extractor, child);\n"
                        + "  selected.field(\"name\", Person::getName, scope);\n"
                        + "  Validator<Person> result = chained.field(\"name\", Person::getName, name -> name.notNull()).build();\n"
                        + "  Validator<String> genericScalar = Validator.builder(String.class)\n"
                        + "      .field(\"length\", String::length, length -> length.rule(value -> value >= 0)).build();\n"
                        + "}\n"
        );
        String genericClient = builderInterfaceClientSource(
                "static <T, B extends Validator.NodeBuilder<T, B>> B configure(\n"
                        + "    B rules, Predicate<? super T> predicate, Consumer<? super B> scope, Validator<? super T> shared) {\n"
                        + "  return rules.rule(predicate).rule(\"code\", predicate).rule(\"code\", \"Message\", predicate)\n"
                        + "      .notNull().notNull(\"required\").notNull(\"required\", \"Required\")\n"
                        + "      .include(shared).custom((value, errors) -> {}).onlyIf(predicate, scope)\n"
                        + "      .anyOf(options -> options.option(child -> {}))\n"
                        + "      .anyOf(\"choice\", options -> options.option(child -> {}))\n"
                        + "      .anyOf(\"choice\", \"Choose\", options -> options.option(child -> {}));\n"
                        + "}\n"
        );
        String markerClient = builderInterfaceClientSource(
                "interface Marker extends Validator.NodeBuilder<String, Marker> { Marker marker(); }\n"
                        + "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                        + "  @Override protected final Marker self() { return this; }\n"
                        + "  final Marker configure() {\n"
                        + "    return self().notNull().rule(value -> true)\n"
                        + "        .onlyIf(value -> true, guarded -> guarded.marker()).marker();\n"
                        + "  }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        return Stream.of(
                Arguments.of("external interface views, PECS and method references", concreteClient),
                Arguments.of("generic public self type across every common overload", genericClient),
                Arguments.of("same-package abstract marker without implementing later-phase methods", markerClient)
        );
    }

    private static Stream<Arguments> invalidBuilderInterfaceClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "field selection is absent from NodeBuilder",
                "Validator.NodeBuilder<Person, Validator.Builder<Person>> node = Validator.builder(Person.class);\n"
                        + "node.field(\"name\", Person::getName, name -> {});"
        );
        addInvalidBuilderClient(cases, "self is not public", "Validator.builder(Person.class).self();");
        addInvalidBuilderClient(
                cases,
                "the internal abstract base is inaccessible to external clients",
                "Validator.AbstractNodeBuilder<Person, Validator.Builder<Person>> internal = null;"
        );
        addInvalidBuilderClient(
                cases,
                "the concrete object implementation stays private",
                "Validator.ObjectBuilderImpl<Person> internal = null;"
        );
        addInvalidBuilderClient(
                cases,
                "a builder cannot be constructed by callers",
                "new Validator.Builder<Person>();"
        );
        addInvalidBuilderClient(
                cases,
                "the factory preserves the class token's type",
                "Validator.Builder<String> wrong = Validator.builder(Person.class);"
        );
        addInvalidBuilderClient(
                cases,
                "the self type must validate the same node type",
                "Validator.NodeBuilder<Person, Validator.Builder<String>> wrong = null;"
        );
        addInvalidBuilderClient(
                cases,
                "predicates cannot consume an unrelated node type",
                "Predicate<String> text = value -> true; Validator.builder(Person.class).rule(text);"
        );
        addInvalidBuilderClient(
                cases,
                "extractors cannot require an unrelated parent type",
                "Function<String, Integer> length = String::length;\n"
                        + "Validator.builder(Person.class).field(\"name\", length, child -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "field callbacks must match the extracted child type",
                "Consumer<Validator.Builder<Integer>> numbers = child -> {};\n"
                        + "Validator.builder(Person.class).field(\"name\", Person::getName, numbers);"
        );
        addInvalidBuilderClient(
                cases,
                "guards must configure the current node's builder",
                "Consumer<Validator.Builder<String>> text = child -> {};\n"
                        + "Validator.builder(Person.class).onlyIf(value -> true, text);"
        );
        addInvalidBuilderClient(
                cases,
                "custom callbacks cannot require an unrelated node type",
                "BiConsumer<String, Validator.ErrorSink> text = (value, errors) -> {};\n"
                        + "Validator.builder(Person.class).custom(text);"
        );
        addInvalidBuilderClient(
                cases,
                "inclusion rejects unrelated validator types",
                "Validator.builder(Person.class).include(Validator.builder(String.class).build());"
        );
        addInvalidBuilderClient(
                cases,
                "inclusion rejects validators narrower than the current node",
                "Validator.builder(Object.class).include(Validator.builder(String.class).build());"
        );
        addInvalidBuilderClient(
                cases,
                "options must configure the current node's builder",
                "Consumer<Validator.Builder<String>> text = child -> {};\n"
                        + "Validator.builder(Person.class).anyOf(options -> options.option(text));"
        );
        return cases.stream();
    }

    private static void addInvalidBuilderClient(List<Arguments> cases, String description, String statements) {
        cases.add(
                Arguments.of(
                        description,
                        builderInterfaceClientSource("static void configure() {\n" + statements + "\n}")
                )
        );
    }

    private static String builderInterfaceClientSource(String members) {
        return "package validatorclient;\n"
                + "import java.util.Objects;\n"
                + "import java.util.function.*;\n"
                + "import org.zeplinko.commons.lang.ext.util.validation.Validator;\n"
                + "public class BuilderClient {\n"
                + "  static class Person { String getName() { return \"Ada\"; } }\n"
                + members + "\n}";
    }

    private static void assertBuilderClientCompilation(String source, boolean expectedSuccess, String description)
            throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Builder API compilation tests require a JDK");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        JavaFileObject input = new SimpleJavaFileObject(
                URI.create("string:///BuilderClient.java"), JavaFileObject.Kind.SOURCE
        ) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        try (
                JavaFileManager files = new ForwardingJavaFileManager<StandardJavaFileManager>(
                        compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)
                ) {
                    @Override
                    public JavaFileObject getJavaFileForOutput(
                            JavaFileManager.Location location,
                            String className,
                            JavaFileObject.Kind kind,
                            FileObject sibling
                    ) {
                        return new SimpleJavaFileObject(
                                URI.create("memory:///" + className.replace('.', '/') + kind.extension), kind
                        ) {
                            @Override
                            public OutputStream openOutputStream() {
                                return new ByteArrayOutputStream();
                            }
                        };
                    }
                }
        ) {
            List<String> options = new ArrayList<>();
            options.add("-proc:none");
            if (compiler.isSupportedOption("--release") >= 0) {
                Collections.addAll(options, "--release", "8");
            } else {
                Collections.addAll(options, "-source", "8", "-target", "8");
            }
            // Newer compilers warn that Java 8 flags are obsolete; keep source
            // diagnostics strict without treating toolchain notices as API errors.
            Collections.addAll(
                    options,
                    "-Xlint:all,-options",
                    "-Werror",
                    "-classpath",
                    System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"))
            );
            boolean compiled = compiler
                    .getTask(null, files, diagnostics, options, null, Collections.singletonList(input))
                    .call();
            String messages = diagnostics.getDiagnostics()
                    .stream()
                    .map(diagnostic -> diagnostic.getKind() + ": " + diagnostic.getMessage(Locale.ROOT))
                    .collect(java.util.stream.Collectors.joining("\n"));
            assertEquals(expectedSuccess, compiled, description + "\n" + messages);
            if (!expectedSuccess) {
                assertTrue(
                        diagnostics.getDiagnostics()
                                .stream()
                                .anyMatch(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR),
                        description + " must fail with a compiler error"
                );
            }
        }
    }

    // P158: newScope() creates an empty, independent builder of the same kind.
    // onlyIf/anyOf start using this hook in their later migration phases.

    @Test
    void whenInspectingNewScopeThenExposesOnlyAProtectedAbstractNoArgumentHookReturningTheSelfType() {
        Method factory = assertDoesNotThrow(
                () -> Validator.AbstractNodeBuilder.class.getDeclaredMethod("newScope"),
                "P158 requires the protected newScope() hook on AbstractNodeBuilder"
        );

        assertTrue(Modifier.isProtected(factory.getModifiers()));
        assertTrue(Modifier.isAbstract(factory.getModifiers()));
        assertFalse(Modifier.isStatic(factory.getModifiers()));
        assertEquals(0, factory.getParameterCount());
        assertSame(Validator.NodeBuilder.class, factory.getReturnType());
        assertEquals(
                Validator.AbstractNodeBuilder.class.getTypeParameters()[1],
                factory.getGenericReturnType()
        );
        for (
            Class<?> contract : Arrays.asList(
                    Validator.NodeBuilder.class,
                    Validator.FieldSelection.class,
                    Validator.Builder.class
            )
        ) {
            assertThrows(NoSuchMethodException.class, () -> contract.getMethod("newScope"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "root", "field", "guard", "option" })
    void givenObjectBuilderAtAnyExistingScopeWhenCreatingNewScopesThenReturnsFreshEmptySameKindFacades(
            String sourceScope
    ) {
        Validator.Builder<?> parent = objectBuilderForScopeCreation(sourceScope);
        parent.rule("parent.invalid", value -> false);

        Validator.Builder<?> first = newObjectBuilderScope(parent);
        Validator.Builder<?> second = newObjectBuilderScope(parent);

        assertNotSame(parent, first);
        assertNotSame(parent, second);
        assertNotSame(first, second);
        assertSame(parent.getClass(), first.getClass());
        assertSame(parent.getClass(), second.getClass());
        assertTrue(first.build().validate(null).isEmpty());
        assertTrue(second.build().validate(null).isEmpty());
        assertSingleErrorAt(parent.build().validate(null), "#", "parent.invalid");
    }

    @Test
    void givenAConfiguredScopeWhenCreatingItsOwnNewScopeThenCreatesAnotherIndependentEmptyBuilder() {
        Validator.Builder<Person> parent = Validator.builder(Person.class).notNull("parent.required");
        Validator.Builder<?> child = newObjectBuilderScope(parent).notNull("child.required");

        Validator.Builder<?> grandchild = newObjectBuilderScope(child);
        Validator.Builder<?> sibling = newObjectBuilderScope(parent);

        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Validator.Builder<?> builder : Arrays.asList(parent, child, grandchild, sibling)) {
            assertTrue(distinct.add(builder));
            assertSame(parent.getClass(), builder.getClass());
        }
        assertSingleErrorAt(parent.build().validate(null), "#", "parent.required");
        assertSingleErrorAt(child.build().validate(null), "#", "child.required");
        assertTrue(grandchild.build().validate(null).isEmpty());
        assertTrue(sibling.build().validate(null).isEmpty());
    }

    @Test
    void givenParentAndSiblingScopesWhenAddingRulesThenKeepsEveryConditionListIndependentInBothDirections() {
        Validator.Builder<Person> parent = Validator.builder(Person.class).rule("parent.original", value -> false);
        Validator.Builder<?> first = newObjectBuilderScope(parent);
        Validator.Builder<?> second = newObjectBuilderScope(parent);

        first.rule("first.original", value -> false);
        second.rule("second.original", value -> false);
        parent.rule("parent.later", value -> false);
        first.rule("first.later", value -> false);

        assertErrorsAt(parent.build().validate(null), "# [parent.original]", "# [parent.later]");
        assertErrorsAt(first.build().validate(null), "# [first.original]", "# [first.later]");
        assertErrorsAt(second.build().validate(null), "# [second.original]");
        assertTrue(newObjectBuilderScope(parent).build().validate(null).isEmpty());
    }

    @Test
    void givenAnUnregisteredFreshScopeWhenAddingFailuresThenDoesNotAttachThoseRulesToItsParent() {
        Validator.Builder<Person> parent = Validator.builder(Person.class);
        Validator.Builder<?> detached = newObjectBuilderScope(parent);

        detached.notNull("detached.required").rule("detached.invalid", value -> false);

        assertTrue(parent.build().validate(null).isEmpty());
        assertErrorsAt(detached.build().validate(null), "# [detached.required]", "# [detached.invalid]");
    }

    @Test
    void givenAParentWithEveryExistingConditionKindWhenCreatingAnEmptyScopeThenCopiesNoRulesAndRunsNoCallbacks() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Object> included = Validator.builder(Object.class).rule(value -> {
            evaluations.incrementAndGet();
            return false;
        }).build();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .notNull()
                .rule(person -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .include(included)
                .custom((person, errors) -> {
                    evaluations.incrementAndGet();
                    errors.add();
                })
                .field("name", person -> {
                    evaluations.incrementAndGet();
                    return person.getName();
                }, name -> {
                    configurations.incrementAndGet();
                    name.notNull();
                })
                .onlyIf(person -> {
                    evaluations.incrementAndGet();
                    return true;
                }, guarded -> {
                    configurations.incrementAndGet();
                    guarded.notNull();
                })
                .anyOf(options -> {
                    configurations.incrementAndGet();
                    options.option(option -> {
                        configurations.incrementAndGet();
                        option.rule(person -> {
                            evaluations.incrementAndGet();
                            return false;
                        });
                    });
                });
        assertEquals(4, configurations.get());
        assertEquals(0, evaluations.get());

        Validator.Builder<?> fresh = newObjectBuilderScope(parent);
        Validator.Builder<?> another = newObjectBuilderScope(parent);
        Validator<?> firstTemplate = fresh.build();
        Validator<?> secondTemplate = fresh.build();
        assertTrue(firstTemplate.validate(null).isEmpty());
        assertTrue(secondTemplate.validate(null).isEmpty());
        assertTrue(another.build().validate(null).isEmpty());
        assertEquals(4, configurations.get(), "Scope creation and build must not replay configuration callbacks");
        assertEquals(0, evaluations.get(), "An empty scope must not execute any of its parent's conditions");
    }

    @Test
    void givenFreshScopesWhenBuildingBeforeAndAfterEditsThenKeepsEachTemplateAndTheParentSnapshotIndependent() {
        Validator.Builder<Person> parent = Validator.builder(Person.class).notNull("parent.required");
        Validator<Person> parentTemplate = parent.build();
        Validator.Builder<?> fresh = newObjectBuilderScope(parent);
        Validator<?> empty = fresh.build();

        fresh.rule("first.invalid", value -> false);
        Validator<?> first = fresh.build();
        fresh.rule("second.invalid", value -> false);
        Validator<?> second = fresh.build();
        parent.rule("parent.later", value -> false);

        assertTrue(empty.validate(null).isEmpty());
        assertErrorsAt(first.validate(null), "# [first.invalid]");
        assertErrorsAt(second.validate(null), "# [first.invalid]", "# [second.invalid]");
        assertErrorsAt(parentTemplate.validate(null), "# [parent.required]");
        assertErrorsAt(parent.build().validate(null), "# [parent.required]", "# [parent.later]");
    }

    @Test
    void givenAnEmptyFreshScopeWhenValidatingNullThenAddsNoImplicitPresenceRuleAndReturnsImmutableResults() {
        Validator.Builder<?> fresh = newObjectBuilderScope(Validator.builder(Person.class).notNull());
        Validator<?> validator = fresh.build();

        List<ValidationError> errors = validator.validate(null);

        assertTrue(errors.isEmpty());
        assertThrows(
                UnsupportedOperationException.class,
                () -> errors.add(new ValidationError("#", "unexpected", "Unexpected"))
        );
        fresh.notNull("fresh.required");
        assertTrue(validator.validate(null).isEmpty());
        assertSingleErrorAt(fresh.build().validate(null), "#", "fresh.required");
    }

    @Test
    void givenANestedFieldBuilderWhenCreatingAFreshScopeThenKeepsItsOwnRootPathAndLeavesTheFieldTemplateUnchanged() {
        AtomicReference<Validator.Builder<String>> field = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class).field("name", Person::getName, name -> {
            field.set(name);
            name.notNull("name.required");
        });

        Validator.Builder<?> fresh = newObjectBuilderScope(field.get()).notNull("fresh.required");

        assertSingleErrorAt(fresh.build().validate(null), "#", "fresh.required");
        assertSingleErrorAt(parent.build().validate(new Person()), "#.name", "name.required");
    }

    @Test
    void givenAFreshObjectScopeWhenSelectingAFieldThenRetainsObjectCapabilitiesAndNormalTraversalPaths() {
        Validator.Builder<?> fresh = newObjectBuilderScope(Validator.builder(Person.class));
        AtomicInteger extractions = new AtomicInteger();
        fresh.field("value", value -> {
            extractions.incrementAndGet();
            return value;
        }, value -> value.notNull());

        assertSingleErrorAt(fresh.build().validate(null), "#.value", "validation.skipped");
        assertEquals(0, extractions.get(), "A fresh object scope keeps the existing null-parent traversal policy");
    }

    @Test
    void givenAFreshScopeWhenCallingSelfThenReturnsThatNewReceiver() throws ReflectiveOperationException {
        Validator.Builder<?> parent = Validator.builder(Person.class);
        Validator.Builder<?> fresh = newObjectBuilderScope(parent);
        Method self = Validator.AbstractNodeBuilder.class.getDeclaredMethod("self");
        self.setAccessible(true);

        assertSame(fresh, self.invoke(fresh));
        assertNotSame(parent, self.invoke(fresh));
    }

    @Test
    void givenInternalGenericAndMarkerProbesWhenCompilingNewScopeThenRetainsBAndSupportsFactoryMethodReferences()
            throws IOException {
        String source = builderInterfaceClientSource(
                "abstract static class GenericProbe<T, B extends Validator.NodeBuilder<T, B>>\n"
                        + "    extends Validator.AbstractNodeBuilder<T, B> {\n"
                        + "  final B createScope() { return newScope(); }\n"
                        + "  final Supplier<? extends B> factory() { return this::newScope; }\n"
                        + "}\n"
                        + "abstract static class ObjectProbe<T> extends Validator.AbstractNodeBuilder<T, Validator.Builder<T>>\n"
                        + "    implements Validator.Builder<T> {\n"
                        + "  final Validator.Builder<T> createScope() {\n"
                        + "    return newScope().field(\"value\", Function.identity(), value -> value.notNull());\n"
                        + "  }\n"
                        + "}\n"
                        + "interface Marker extends Validator.NodeBuilder<String, Marker> { Marker marker(); }\n"
                        + "abstract static class MarkerProbe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                        + "  final Marker createScope() { return newScope().notNull().marker(); }\n"
                        + "  final Supplier<Marker> factory() { return this::newScope; }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");

        assertBuilderClientCompilation(source, true, "newScope preserves the facade type without unchecked casts");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidNewScopeClients")
    void givenInvalidScopeFactoryClientWhenCompilingThenRejectsPublicAccessWrongNodeTypesAndSelectorLeakage(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidNewScopeClients() {
        String publicAccess = builderInterfaceClientSource(
                "static void configure() { Validator.builder(Person.class).newScope(); }"
        );
        String nodeAccess = builderInterfaceClientSource(
                "static void configure() {\n"
                        + "  Validator.NodeBuilder<Person, Validator.Builder<Person>> node = Validator.builder(Person.class);\n"
                        + "  node.newScope();\n"
                        + "}"
        );
        String wrongNode = builderInterfaceClientSource(
                "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Validator.Builder<String>> {\n"
                        + "  final Validator.Builder<Integer> createScope() { return newScope(); }\n"
                        + "}"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        String wrongOverride = builderInterfaceClientSource(
                "abstract static class Probe extends Validator.AbstractNodeBuilder<Person, Validator.Builder<Person>> {\n"
                        + "  @Override protected Validator.Builder<String> newScope() { return Validator.builder(String.class); }\n"
                        + "}"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        String selectorLeakage = builderInterfaceClientSource(
                "interface Marker extends Validator.NodeBuilder<String, Marker> {}\n"
                        + "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                        + "  final void configure() { newScope().field(\"value\", Function.identity(), value -> {}); }\n"
                        + "}"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        return Stream.of(
                Arguments.of("newScope is absent from the public object facade", publicAccess),
                Arguments.of("newScope is absent from the common node contract", nodeAccess),
                Arguments.of("newScope retains the validated node type", wrongNode),
                Arguments.of("implementations cannot return another node type", wrongOverride),
                Arguments.of("node-only scopes do not acquire field selection", selectorLeakage)
        );
    }

    private static Validator.Builder<?> objectBuilderForScopeCreation(String scope) {
        Validator.Builder<Person> root = Validator.builder(Person.class);
        AtomicReference<Validator.Builder<?>> captured = new AtomicReference<>();
        switch (scope) {
            case "root":
                return root;
            case "field":
                root.field("name", Person::getName, captured::set);
                break;
            case "guard":
                root.onlyIf(person -> true, captured::set);
                break;
            case "option":
                root.anyOf(options -> options.option(captured::set));
                break;
            default:
                throw new AssertionError("Unknown scope: " + scope);
        }
        assertNotNull(captured.get());
        return captured.get();
    }

    private static Validator.Builder<?> newObjectBuilderScope(Validator.NodeBuilder<?, ?> parent) {
        Method factory = assertDoesNotThrow(
                () -> Validator.AbstractNodeBuilder.class.getDeclaredMethod("newScope"),
                "P158 requires the protected newScope() hook on AbstractNodeBuilder"
        );
        factory.setAccessible(true);
        Object scope = assertDoesNotThrow(() -> factory.invoke(parent));
        assertNotNull(scope, "newScope must return a builder");
        assertTrue(scope instanceof Validator.Builder<?>, "An object scope must retain the object-builder facade");
        return (Validator.Builder<?>) scope;
    }

    // P159: the shared base builds snapshots through one private engine per node.
    // Other common method bodies migrate in P160 and subsequent phases.

    @Test
    void whenInspectingBuildImplementationThenInheritsOnePublicFinalTypedMethodFromTheSharedBase() {
        Method build = assertDoesNotThrow(
                () -> Validator.AbstractNodeBuilder.class.getDeclaredMethod("build"),
                "P159 moves build() into AbstractNodeBuilder"
        );

        assertTrue(Modifier.isPublic(build.getModifiers()));
        assertTrue(Modifier.isFinal(build.getModifiers()));
        assertFalse(Modifier.isAbstract(build.getModifiers()));
        assertSame(Validator.class, build.getReturnType());
        ParameterizedType returned = (ParameterizedType) build.getGenericReturnType();
        assertArrayEquals(
                new Type[] { Validator.AbstractNodeBuilder.class.getTypeParameters()[0] },
                returned.getActualTypeArguments()
        );
        Class<?> implementation = Validator.builder(Person.class).getClass();
        assertThrows(NoSuchMethodException.class, () -> implementation.getDeclaredMethod("build"));
        assertSame(
                Validator.AbstractNodeBuilder.class,
                assertDoesNotThrow(() -> implementation.getMethod("build")).getDeclaringClass()
        );
    }

    @Test
    void whenInspectingBuilderStateThenKeepsConditionStorageInsideAPrivateEngineOwnedByTheSharedBase() {
        Class<?> engine = builderEngineType();
        assertTrue(Modifier.isPrivate(engine.getModifiers()));
        assertTrue(Modifier.isStatic(engine.getModifiers()));
        assertEquals(1, engine.getTypeParameters().length);
        Field owner = builderEngineField();
        assertTrue(Modifier.isPrivate(owner.getModifiers()));
        assertTrue(Modifier.isFinal(owner.getModifiers()));
        ParameterizedType engineType = (ParameterizedType) owner.getGenericType();
        assertArrayEquals(
                new Type[] { Validator.AbstractNodeBuilder.class.getTypeParameters()[0] },
                engineType.getActualTypeArguments()
        );
        List<Field> storage = Arrays.stream(engine.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()))
                .filter(field -> Collection.class.isAssignableFrom(field.getType()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, storage.size(), "The engine owns the condition-builder collection");
        assertTrue(Modifier.isPrivate(storage.get(0).getModifiers()));

        for (
            Class<?> type : Arrays
                    .asList(Validator.AbstractNodeBuilder.class, Validator.builder(Person.class).getClass())
        ) {
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    assertFalse(
                            Collection.class.isAssignableFrom(field.getType()),
                            "Condition storage belongs to the engine: " + field.toGenericString()
                    );
                }
            }
        }
    }

    @Test
    void givenRootFieldGuardOptionAndFreshBuildersWhenBuildingThenEachKeepsItsOwnEngineAndStorage()
            throws IllegalAccessException {
        List<Validator.NodeBuilder<?, ?>> scopes = new ArrayList<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class);
        scopes.add(parent);
        parent.field("name", Person::getName, scopes::add)
                .onlyIf(person -> true, scopes::add)
                .anyOf(options -> options.option(scopes::add));
        scopes.add(newObjectBuilderScope(parent));
        Field owner = builderEngineField();
        owner.setAccessible(true);
        Set<Object> engines = Collections.newSetFromMap(new IdentityHashMap<>());

        assertEquals(5, scopes.size());
        for (Validator.NodeBuilder<?, ?> scope : scopes) {
            Object engine = owner.get(scope);
            assertNotNull(engine);
            assertTrue(engines.add(engine), "Every node must own a distinct engine");
            scope.build();
            scope.build();
            assertSame(engine, owner.get(scope), "Building must not replace the configuration owner");
        }
    }

    @Test
    void whenInspectingBuilderBoundariesThenExposesNoEngineOrConditionListAccessorAndKeepsEnginesOutOfBuiltValidators() {
        Class<?> engine = builderEngineType();
        for (
            Class<?> contract : Arrays.asList(
                    Validator.NodeBuilder.class,
                    Validator.FieldSelection.class,
                    Validator.Builder.class,
                    Validator.AbstractNodeBuilder.class
            )
        ) {
            for (Method method : contract.getDeclaredMethods()) {
                // Java 8 generates synthetic accessors for private members shared by nested
                // classes.
                if (!method.isSynthetic() && !Modifier.isPrivate(method.getModifiers())) {
                    assertNotEquals(engine, method.getReturnType(), method.toGenericString());
                    assertFalse(Collection.class.isAssignableFrom(method.getReturnType()), method.toGenericString());
                }
            }
        }
        for (Field field : Validator.class.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                assertNotEquals(engine, field.getType(), "Built validators must retain snapshots, not their engine");
                assertFalse(Validator.NodeBuilder.class.isAssignableFrom(field.getType()), field.toGenericString());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenEveryExistingConditionKindWhenBuildingRepeatedlyThenPreservesAllRegistrationsWithoutExecutingOrDuplicatingThem(
            boolean nullRoot
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Object> shared = Validator.builder(Object.class).rule("included.invalid", value -> {
            evaluations.incrementAndGet();
            return false;
        }).build();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .notNull("root.required")
                .rule("root.invalid", person -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .include(shared)
                .custom((person, errors) -> {
                    evaluations.incrementAndGet();
                    errors.add("custom.invalid", "Custom message", Collections.singletonMap("source", "custom"));
                })
                .field("name", person -> {
                    evaluations.incrementAndGet();
                    return person.getName();
                }, name -> {
                    configurations.incrementAndGet();
                    name.rule("name.invalid", value -> {
                        evaluations.incrementAndGet();
                        return false;
                    });
                })
                .onlyIf(person -> {
                    evaluations.incrementAndGet();
                    return true;
                }, guarded -> {
                    configurations.incrementAndGet();
                    guarded.notNull("guard.required").rule("guard.invalid", person -> {
                        evaluations.incrementAndGet();
                        return false;
                    });
                })
                .anyOf("choice.invalid", "Choose", options -> {
                    configurations.incrementAndGet();
                    options.option(option -> {
                        configurations.incrementAndGet();
                        option.rule("option.invalid", person -> {
                            evaluations.incrementAndGet();
                            return false;
                        });
                    });
                });

        Validator<Person> first = parent.build();
        Validator<Person> second = parent.build();
        assertEquals(4, configurations.get());
        assertEquals(0, evaluations.get());
        Person input = nullRoot ? null : new Person();
        List<String> expected = new ArrayList<>(
                Arrays.asList(
                        "# [root.invalid]",
                        "# [included.invalid]",
                        "# [custom.invalid]",
                        "# [guard.invalid]",
                        "# [choice.invalid]"
                )
        );
        expected.add(nullRoot ? "#.name [validation.skipped]" : "#.name [name.invalid]");
        if (nullRoot) {
            expected.add("# [root.required]");
            expected.add("# [guard.required]");
        }
        String[] expectedErrors = expected.toArray(new String[0]);
        List<ValidationError> firstErrors = first.validate(input);
        assertErrorsAt(firstErrors, expectedErrors);
        assertEquals(nullRoot ? 6 : 8, evaluations.get());
        assertErrorsAt(second.validate(input), expectedErrors);
        assertEquals(nullRoot ? 12 : 16, evaluations.get());
        assertErrorsAt(firstErrors, expectedErrors);
        ValidationError choice = firstErrors.stream()
                .filter(error -> "choice.invalid".equals(error.getCode()))
                .findFirst()
                .get();
        assertErrorsAt(anyOfOptionErrors(choice, 0), "# [option.invalid]");
        assertAnyOfDiagnosticsImmutable(choice);
        ValidationError custom = firstErrors.stream()
                .filter(error -> "custom.invalid".equals(error.getCode()))
                .findFirst()
                .get();
        assertAddedMetadata(
                custom,
                "#",
                "custom.invalid",
                "Custom message",
                Collections.singletonMap("source", "custom")
        );
        assertEquals(4, configurations.get());
    }

    @Test
    void givenRetainedFieldGuardAndOptionBuildersWhenBuildingAcrossDeepEditsThenRecursivelySnapshotsTheMixedGraph() {
        AtomicReference<Validator.Builder<String>> leaf = new AtomicReference<>();
        AtomicReference<Validator.Builder<Address>> option = new AtomicReference<>();
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                    configurations.incrementAndGet();
                    address.onlyIf(value -> true, guarded -> {
                        configurations.incrementAndGet();
                        guarded.anyOf("address.choice", "Choose address", options -> {
                            configurations.incrementAndGet();
                            options.option(branch -> {
                                configurations.incrementAndGet();
                                option.set(branch);
                                branch.field("streetName", Address::getStreetName, street -> {
                                    configurations.incrementAndGet();
                                    leaf.set(street);
                                    street.rule("leaf.original", value -> false);
                                });
                            });
                        });
                    });
                });
        assertNotNull(leaf.get());
        assertNotNull(option.get());
        leaf.get().rule("leaf.before", value -> false);
        option.get().rule("option.before", value -> false);
        Validator<Person> first = parent.build();
        leaf.get().rule("leaf.after", value -> false);
        option.get().rule("option.after", value -> false);
        Validator<Person> second = parent.build();
        leaf.get().rule("leaf.unbuilt", value -> false);
        option.get().rule("option.unbuilt", value -> false);
        Person input = new Person(new Address("Main Street"));

        ValidationError firstChoice = assertSingleErrorAt(first.validate(input), "#.address", "address.choice");
        ValidationError secondChoice = assertSingleErrorAt(second.validate(input), "#.address", "address.choice");
        assertErrorsAt(
                anyOfOptionErrors(firstChoice, 0),
                "#.address.streetName [leaf.original]",
                "#.address.streetName [leaf.before]",
                "#.address [option.before]"
        );
        assertErrorsAt(
                anyOfOptionErrors(secondChoice, 0),
                "#.address.streetName [leaf.original]",
                "#.address.streetName [leaf.before]",
                "#.address [option.before]",
                "#.address.streetName [leaf.after]",
                "#.address [option.after]"
        );
        assertAnyOfDiagnosticsImmutable(firstChoice);
        assertAnyOfDiagnosticsImmutable(secondChoice);
        assertEquals(5, configurations.get());
    }

    @ParameterizedTest
    @ValueSource(strings = { "root", "field", "guard", "option" })
    void givenAnInvalidNestedTemplateWhenBuildFailsAndTheConfigurationIsRepairedThenRetainsEveryRegistrationAndEarlierSnapshot(
            String scope
    ) {
        AtomicReference<Validator.AnyOfOptions<Person, Validator.Builder<Person>>> repairable = new AtomicReference<>();
        AtomicInteger configurations = new AtomicInteger();
        Consumer<Validator.Builder<Person>> invalidBlock = rules -> {
            configurations.incrementAndGet();
            rules.rule("block.before", person -> false)
                    .anyOf("pending.invalid", "Pending", repairable::set)
                    .rule("block.after", person -> false);
        };
        Validator.Builder<Person> parent = Validator.builder(Person.class).rule("root.original", person -> false);
        Validator<Person> original = parent.build();
        switch (scope) {
            case "root":
                invalidBlock.accept(parent);
                break;
            case "field":
                parent.field("copy", Function.identity(), invalidBlock);
                break;
            case "guard":
                parent.onlyIf(person -> true, invalidBlock);
                break;
            case "option":
                parent.anyOf(options -> options.option(invalidBlock));
                break;
            default:
                throw new AssertionError("Unknown scope: " + scope);
        }
        assertNotNull(repairable.get());
        assertThrows(RuntimeException.class, parent::build);
        assertThrows(RuntimeException.class, parent::build);
        parent.rule("root.after.failure", person -> false);
        repairable.get().option(branch -> branch.rule("repaired.invalid", person -> false));

        Validator<Person> repaired = assertDoesNotThrow(parent::build);
        Validator<Person> repeated = assertDoesNotThrow(parent::build);
        Person input = new Person();
        for (Validator<Person> snapshot : Arrays.asList(repaired, repeated)) {
            List<ValidationError> errors = snapshot.validate(input);
            List<ValidationError> blockErrors;
            if ("option".equals(scope)) {
                assertErrorsAt(errors, "# [root.original]", "# [root.after.failure]", "# [anyOf.unsatisfied]");
                ValidationError outer = errors.stream()
                        .filter(error -> "anyOf.unsatisfied".equals(error.getCode()))
                        .findFirst()
                        .get();
                blockErrors = anyOfOptionErrors(outer, 0);
                assertErrorsAt(blockErrors, "# [block.before]", "# [pending.invalid]", "# [block.after]");
                assertAnyOfDiagnosticsImmutable(outer);
            } else {
                String path = "field".equals(scope) ? "#.copy" : "#";
                assertErrorsAt(
                        errors,
                        "# [root.original]",
                        "# [root.after.failure]",
                        path + " [block.before]",
                        path + " [pending.invalid]",
                        path + " [block.after]"
                );
                blockErrors = errors;
            }
            ValidationError pending = blockErrors.stream()
                    .filter(error -> "pending.invalid".equals(error.getCode()))
                    .findFirst()
                    .get();
            assertErrorsAt(anyOfOptionErrors(pending, 0), pending.getPath() + " [repaired.invalid]");
            assertAnyOfDiagnosticsImmutable(pending);
        }
        assertSingleErrorAt(original.validate(input), "#", "root.original");
        assertEquals(1, configurations.get(), "Retrying build must not replay configuration callbacks");
    }

    @Test
    void givenAnAbstractGenericFacadeWhenCallingSuperBuildThenCompilesWithTheTypedSharedImplementation()
            throws IOException {
        String source = builderInterfaceClientSource(
                "abstract static class Probe<T, B extends Validator.NodeBuilder<T, B>>\n"
                        + "    extends Validator.AbstractNodeBuilder<T, B> {\n"
                        + "  final Validator<T> snapshot() { return super.build(); }\n"
                        + "  final Supplier<Validator<T>> snapshots() { return super::build; }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");

        assertBuilderClientCompilation(source, true, "The base owns a usable implementation of build()");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidEngineBuildClients")
    void givenAnInvalidEngineOrBuildClientWhenCompilingThenRejectsImplementationAccessAndBuildOverrides(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidEngineBuildClients() {
        String override = builderInterfaceClientSource(
                "abstract static class Probe<T> extends Validator.AbstractNodeBuilder<T, Validator.Builder<T>> {\n"
                        + "  @Override public Validator<T> build() { return null; }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        String engineAccess = builderInterfaceClientSource(
                "Validator.BuilderEngine<Person> engine;"
        );
        return Stream.of(
                Arguments.of("facades cannot replace the final shared build implementation", override),
                Arguments.of("the engine stays inaccessible to external callers", engineAccess)
        );
    }

    private static Class<?> builderEngineType() {
        return Arrays.stream(Validator.class.getDeclaredClasses())
                .filter(type -> "BuilderEngine".equals(type.getSimpleName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("P159 introduces a private BuilderEngine<T>"));
    }

    private static Field builderEngineField() {
        Class<?> engine = builderEngineType();
        List<Field> owners = Arrays.stream(Validator.AbstractNodeBuilder.class.getDeclaredFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()))
                .filter(field -> engine.equals(field.getType()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, owners.size(), "The shared base must own exactly one engine reference per builder");
        return owners.get(0);
    }

    // P160-P162: all rule overloads share the implementation in
    // AbstractNodeBuilder.

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedRuleOverloads")
    void givenRuleOverloadWhenInspectingItsImplementationThenFindsOnePublicFinalBodyInTheBaseWithoutAnObjectOverride(
            String description,
            Class<?>[] parameters
    ) {
        Method rule = sharedRuleMethod(parameters);

        assertTrue(Modifier.isPublic(rule.getModifiers()), description);
        assertTrue(Modifier.isFinal(rule.getModifiers()), description);
        assertFalse(Modifier.isAbstract(rule.getModifiers()), description);
        assertFalse(Modifier.isStatic(rule.getModifiers()), description);
        for (Method method : Validator.builder(Person.class).getClass().getDeclaredMethods()) {
            if (!method.isSynthetic() && "rule".equals(method.getName())) {
                assertFalse(
                        Arrays.equals(parameters, method.getParameterTypes()),
                        "ObjectBuilderImpl must inherit " + description
                );
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedRuleOverloads")
    void givenSharedRuleOverloadWhenInspectingItsSignatureThenReturnsBAndAcceptsTheNodeTypeOrASupertype(
            String description,
            Class<?>[] parameters
    ) {
        Method rule = sharedRuleMethod(parameters);

        assertSame(Validator.NodeBuilder.class, rule.getReturnType(), description);
        assertEquals(
                Validator.AbstractNodeBuilder.class.getTypeParameters()[1],
                rule.getGenericReturnType(),
                description
        );
        ParameterizedType predicate = (ParameterizedType) rule.getGenericParameterTypes()[parameters.length - 1];
        assertSame(Predicate.class, predicate.getRawType(), description);
        WildcardType acceptedNode = (WildcardType) predicate.getActualTypeArguments()[0];
        assertArrayEquals(
                new Type[] { Validator.AbstractNodeBuilder.class.getTypeParameters()[0] },
                acceptedNode.getLowerBounds(),
                description
        );
        assertArrayEquals(new Type[] { Object.class }, acceptedNode.getUpperBounds(), description);
    }

    @ParameterizedTest(name = "arguments={0}, scope={1}, input={2}")
    @MethodSource("ruleOverloadNodeCases")
    void givenNullableNodeAndSupertypePredicateWhenConfiguringAnyRuleOverloadThenReturnsTheReceiverAndRegistersOneFailureWithExactMetadata(
            int parameterCount,
            String scope,
            String input
    ) {
        List<Object> observed = new ArrayList<>();
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger independentEvaluations = new AtomicInteger();
        String customCode = " #.metadata[7] ";
        String customMessage = "\tExact message\n";
        String expectedCode = parameterCount == 1 ? "rule.unsatisfied" : customCode;
        String expectedMessage = parameterCount == 3 ? customMessage : "Rule was not satisfied";
        Predicate<Object> predicate = value -> {
            observed.add(value);
            return false;
        };
        Function<String, List<ValidationError>> validate = rulesInScope(scope, rules -> {
            configurations.incrementAndGet();
            Validator.Builder<String> returned = registerRuleOverload(
                    rules,
                    parameterCount,
                    customCode,
                    customMessage,
                    predicate
            );
            assertSame(rules, returned);
            returned.rule("independent", "Independent", value -> {
                independentEvaluations.incrementAndGet();
                return true;
            });
        });
        assertEquals(1, configurations.get());
        assertTrue(observed.isEmpty(), "Configuration and build must not evaluate the predicate");
        assertEquals(0, independentEvaluations.get());

        List<ValidationError> errors = ruleErrorsAtScope(scope, validate.apply(input));
        String path = "field".equals(scope) ? "#.name" : "#";
        ValidationError error = assertSingleErrorAt(errors, path, expectedCode);

        assertAddedMetadata(error, path, expectedCode, expectedMessage, Collections.emptyMap());
        assertEquals(
                Collections.singletonList(input),
                observed,
                "Delegating overloads must register the predicate once"
        );
        assertEquals(1, independentEvaluations.get());
        assertEquals(1, configurations.get());
    }

    @ParameterizedTest(name = "arguments={0}, scope={1}")
    @MethodSource("ruleOverloadScopes")
    void givenAnAnonymousRuntimeFailureInAnyRuleOverloadWhenValidatingThenPreservesDiagnosticsAndContinuesIndependentRules(
            int parameterCount,
            String scope
    ) {
        RuntimeException failure = new RuntimeException("Predicate failed") {
            private static final long serialVersionUID = 1L;
        };
        AtomicInteger independentEvaluations = new AtomicInteger();
        Function<String, List<ValidationError>> validate = rulesInScope(
                scope,
                rules -> registerRuleOverload(
                        rules,
                        parameterCount,
                        "original.code",
                        "Original message",
                        value -> {
                            throw failure;
                        }
                ).rule("independent.invalid", "Independent message", value -> {
                    independentEvaluations.incrementAndGet();
                    return false;
                })
        );

        List<ValidationError> errors = ruleErrorsAtScope(scope, validate.apply(null));
        String path = "field".equals(scope) ? "#.name" : "#";

        assertErrorsAt(errors, path + " [validation.executionFailed]", path + " [independent.invalid]");
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, failure.getClass(), "Predicate failed");
        assertEmptyImmutableAttributes(execution);
        assertEquals(1, independentEvaluations.get());
    }

    @ParameterizedTest(name = "arguments={0}, scope={1}")
    @MethodSource("ruleOverloadScopes")
    void givenAJvmErrorInAnyRuleOverloadWhenValidatingThenPropagatesTheSameErrorAcrossEveryScope(
            int parameterCount,
            String scope
    ) {
        AssertionError failure = new AssertionError("Fatal predicate");
        Function<String, List<ValidationError>> validate = rulesInScope(
                scope,
                rules -> registerRuleOverload(
                        rules,
                        parameterCount,
                        "original.code",
                        "Original message",
                        value -> {
                            throw failure;
                        }
                )
        );

        assertSame(failure, assertThrows(AssertionError.class, () -> validate.apply(null)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedRuleOverloads")
    void givenAbstractGenericObjectAndMarkerFacadesWhenCallingASharedRuleOverloadThenPreservesTypedChainingWithoutCasts(
            String description,
            Class<?>[] parameters
    ) throws IOException {
        String invocation = sharedRuleInvocation(parameters.length);
        String source = builderInterfaceClientSource(
                "abstract static class GenericProbe<T, B extends Validator.NodeBuilder<T, B>>\n"
                        + "    extends Validator.AbstractNodeBuilder<T, B> {\n"
                        + "  final B add(Predicate<? super T> predicate) { return " + invocation + "; }\n"
                        + "}\n"
                        + "abstract static class ObjectProbe<T> extends Validator.AbstractNodeBuilder<T, Validator.Builder<T>>\n"
                        + "    implements Validator.Builder<T> {\n"
                        + "  final Validator.Builder<T> add(Predicate<Object> predicate) {\n"
                        + "    return " + invocation
                        + ".field(\"value\", Function.identity(), value -> value.notNull());\n"
                        + "  }\n"
                        + "}\n"
                        + "interface Marker extends Validator.NodeBuilder<CharSequence, Marker> { Marker marker(); }\n"
                        + "abstract static class MarkerProbe extends Validator.AbstractNodeBuilder<CharSequence, Marker> implements Marker {\n"
                        + "  final Marker add(Predicate<Object> predicate) { return " + invocation + ".marker(); }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");

        assertBuilderClientCompilation(source, true, description + " retains B and PECS");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSharedRuleClients")
    void givenAnInvalidSharedRuleClientWhenCompilingThenRejectsOverridesWrongPredicatesAndFieldSelectionLeakage(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidSharedRuleClients() {
        List<Arguments> cases = new ArrayList<>();
        for (int parameterCount = 1; parameterCount <= 3; parameterCount++) {
            String parameters = "Predicate<? super T> predicate";
            if (parameterCount == 2) {
                parameters = "String code, " + parameters;
            } else if (parameterCount == 3) {
                parameters = "String code, String message, " + parameters;
            }
            String invocation = sharedRuleInvocation(parameterCount);
            String override = builderInterfaceClientSource(
                    "abstract static class Probe<T, B extends Validator.NodeBuilder<T, B>> extends Validator.AbstractNodeBuilder<T, B> {\n"
                            + "  @Override public B rule(" + parameters + ") { return self(); }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            String wrongPredicate = builderInterfaceClientSource(
                    "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Validator.Builder<String>> {\n"
                            + "  final void add(Predicate<Integer> predicate) { " + invocation + "; }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            String selectorLeakage = builderInterfaceClientSource(
                    "interface Marker extends Validator.NodeBuilder<String, Marker> {}\n"
                            + "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                            + "  final void add(Predicate<String> predicate) { " + invocation
                            + ".field(\"value\", Function.identity(), value -> {}); }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            cases.add(Arguments.of("rule with " + parameterCount + " arguments cannot be overridden", override));
            cases.add(
                    Arguments.of(
                            "rule with " + parameterCount + " arguments rejects an unrelated predicate",
                            wrongPredicate
                    )
            );
            cases.add(
                    Arguments.of(
                            "rule with " + parameterCount + " arguments keeps field selection off node-only facades",
                            selectorLeakage
                    )
            );
        }
        return cases.stream();
    }

    private static Stream<Arguments> sharedRuleOverloads() {
        return Stream.of(
                Arguments.of("rule(predicate)", new Class<?>[] { Predicate.class }),
                Arguments.of("rule(code, predicate)", new Class<?>[] { String.class, Predicate.class }),
                Arguments.of(
                        "rule(code, message, predicate)",
                        new Class<?>[] { String.class, String.class, Predicate.class }
                )
        );
    }

    private static Stream<Arguments> ruleOverloadScopes() {
        return Stream.of(1, 2, 3)
                .flatMap(
                        parameterCount -> Stream.of("root", "field", "guard", "option")
                                .map(scope -> Arguments.of(parameterCount, scope))
                );
    }

    private static Stream<Arguments> ruleOverloadNodeCases() {
        return Stream.of(1, 2, 3)
                .flatMap(
                        parameterCount -> Stream.of("root", "field", "guard", "option")
                                .flatMap(
                                        scope -> Stream.of(
                                                Arguments.of(parameterCount, scope, null),
                                                Arguments.of(parameterCount, scope, "Ada")
                                        )
                                )
                );
    }

    private static String sharedRuleInvocation(int parameterCount) {
        if (parameterCount == 1) {
            return "super.rule(predicate)";
        }
        if (parameterCount == 2) {
            return "super.rule(\"code\", predicate)";
        }
        if (parameterCount == 3) {
            return "super.rule(\"code\", \"Message\", predicate)";
        }
        throw new AssertionError("Unknown rule overload: " + parameterCount);
    }

    private static <T, B extends Validator.NodeBuilder<T, B>> B registerRuleOverload(
            B rules,
            int parameterCount,
            String code,
            String message,
            Predicate<? super T> predicate
    ) {
        if (parameterCount == 1) {
            return rules.rule(predicate);
        }
        if (parameterCount == 2) {
            return rules.rule(code, predicate);
        }
        if (parameterCount == 3) {
            return rules.rule(code, message, predicate);
        }
        throw new AssertionError("Unknown rule overload: " + parameterCount);
    }

    private static Function<String, List<ValidationError>> rulesInScope(
            String scope,
            Consumer<Validator.Builder<String>> configure
    ) {
        if ("field".equals(scope)) {
            Validator<Person> validator = Validator.builder(Person.class)
                    .field("name", Person::getName, configure)
                    .build();
            return value -> validator.validate(new Person(value, null, 18, Collections.emptyList()));
        }
        Validator.Builder<String> parent = Validator.builder(String.class);
        switch (scope) {
            case "root":
                configure.accept(parent);
                break;
            case "guard":
                parent.onlyIf(value -> true, configure);
                break;
            case "option":
                parent.anyOf(options -> options.option(configure));
                break;
            default:
                throw new AssertionError("Unknown scope: " + scope);
        }
        return parent.build()::validate;
    }

    private static List<ValidationError> ruleErrorsAtScope(String scope, List<ValidationError> errors) {
        if (!"option".equals(scope)) {
            return errors;
        }
        ValidationError choice = assertSingleErrorAt(errors, "#", "anyOf.unsatisfied");
        assertAnyOfOptionIndexes(choice, 0);
        assertAnyOfDiagnosticsImmutable(choice);
        return anyOfOptionErrors(choice, 0);
    }

    private static Method sharedRuleMethod(Class<?>[] parameters) {
        return assertDoesNotThrow(
                () -> Validator.AbstractNodeBuilder.class.getDeclaredMethod("rule", parameters),
                "P160-P162 place every rule overload in AbstractNodeBuilder"
        );
    }

    // P163-P165: share all notNull overloads through the existing rule pipeline.

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedNotNullOverloads")
    void givenNotNullOverloadWhenInspectingItsImplementationThenFindsOnePublicFinalSelfTypedMethodInTheBaseWithoutAnObjectOverride(
            String description,
            Class<?>[] parameters
    ) {
        Method method = assertDoesNotThrow(
                () -> Validator.AbstractNodeBuilder.class.getDeclaredMethod("notNull", parameters),
                "P163-P165 move " + description + " into AbstractNodeBuilder"
        );

        assertTrue(Modifier.isPublic(method.getModifiers()), description);
        assertTrue(Modifier.isFinal(method.getModifiers()), description);
        assertFalse(Modifier.isAbstract(method.getModifiers()), description);
        assertFalse(Modifier.isStatic(method.getModifiers()), description);
        assertSame(Validator.NodeBuilder.class, method.getReturnType(), description);
        assertEquals(
                Validator.AbstractNodeBuilder.class.getTypeParameters()[1],
                method.getGenericReturnType(),
                description
        );
        for (Method declared : Validator.builder(Person.class).getClass().getDeclaredMethods()) {
            if (!declared.isSynthetic() && "notNull".equals(declared.getName())) {
                assertFalse(
                        Arrays.equals(parameters, declared.getParameterTypes()),
                        "ObjectBuilderImpl must inherit " + description
                );
            }
        }
    }

    @ParameterizedTest(name = "arguments={0}, scope={1}, input={2}")
    @MethodSource("notNullOverloadNodeCases")
    void givenANullEmptyOrNonemptyNodeWhenUsingAnyNotNullOverloadThenReturnsTheSameReceiverAndReportsOnlyNullWithExactMetadata(
            int parameterCount,
            String scope,
            String input
    ) {
        String code = " #.presence[7] ";
        String message = "\t \n";
        String expectedCode = parameterCount == 0 ? "notNull" : code;
        String expectedMessage = parameterCount == 2 ? message : "Rule was not satisfied";
        AtomicInteger configurations = new AtomicInteger();
        List<String> independentInputs = new ArrayList<>();
        Function<String, List<ValidationError>> validate = rulesInScope(scope, rules -> {
            configurations.incrementAndGet();
            Validator.Builder<String> returned = registerNotNullOverload(rules, parameterCount, code, message);
            assertSame(rules, returned);
            returned.rule("independent", "Independent", value -> {
                independentInputs.add(value);
                return true;
            });
        });
        assertEquals(1, configurations.get());
        assertTrue(independentInputs.isEmpty(), "Configuration and build must not evaluate predicates");

        List<ValidationError> errors = validate.apply(input);

        if (input == null) {
            String path = "field".equals(scope) ? "#.name" : "#";
            ValidationError error = assertSingleErrorAt(ruleErrorsAtScope(scope, errors), path, expectedCode);
            assertAddedMetadata(error, path, expectedCode, expectedMessage, Collections.emptyMap());
        } else {
            assertTrue(errors.isEmpty(), "Every non-null value, including the empty string, satisfies notNull");
        }
        assertEquals(
                Collections.singletonList(input),
                independentInputs,
                "Presence checks must not suppress other rules"
        );
        assertEquals(1, configurations.get());
    }

    @ParameterizedTest(name = "arguments={0}, scope={1}")
    @MethodSource("notNullOverloadScopes")
    void givenANullNodeAndAPresenceFailureWhenLaterPredicatesDereferenceOrRejectItThenCollectsAllThreeFailures(
            int parameterCount,
            String scope
    ) {
        AtomicInteger independentEvaluations = new AtomicInteger();
        Function<String, List<ValidationError>> validate = rulesInScope(
                scope,
                rules -> registerNotNullOverload(
                        rules,
                        parameterCount,
                        "value.required",
                        "Required"
                ).rule("length.invalid", "Length", value -> value.length() > 0)
                        .rule("independent.invalid", "Independent", value -> {
                            independentEvaluations.incrementAndGet();
                            return false;
                        })
        );

        List<ValidationError> errors = ruleErrorsAtScope(scope, validate.apply(null));
        String path = "field".equals(scope) ? "#.name" : "#";
        String presenceCode = parameterCount == 0 ? "notNull" : "value.required";

        assertErrorsAt(
                errors,
                path + " [" + presenceCode + "]",
                path + " [validation.executionFailed]",
                path + " [independent.invalid]"
        );
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, NullPointerException.class, null);
        assertEquals(1, independentEvaluations.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedNotNullOverloads")
    void givenANotNullRuleInsideAFalseGuardWhenValidatingNullThenIntentionallySkipsThePresenceCheckWithoutAnError(
            String description,
            Class<?>[] parameters
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger guards = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class).onlyIf(value -> {
            guards.incrementAndGet();
            return false;
        }, rules -> {
            configurations.incrementAndGet();
            registerNotNullOverload(rules, parameters.length, "value.required", "Required");
        }).build();
        assertEquals(1, configurations.get(), description);
        assertEquals(0, guards.get(), description);

        assertTrue(validator.validate(null).isEmpty(), description);

        assertEquals(1, guards.get(), description);
        assertEquals(1, configurations.get(), description);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedNotNullOverloads")
    void givenTheSameNotNullOverloadAddedBetweenBuildsWhenValidatingNullThenRetainsBothDeclarationsOnlyInTheLaterSnapshot(
            String description,
            Class<?>[] parameters
    ) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        registerNotNullOverload(builder, parameters.length, "value.required", "Required");
        Validator<String> first = builder.build();
        registerNotNullOverload(builder, parameters.length, "value.required", "Required");
        Validator<String> second = builder.build();
        String code = parameters.length == 0 ? "notNull" : "value.required";

        assertSingleErrorAt(first.validate(null), "#", code);
        assertErrorsAt(second.validate(null), "# [" + code + "]", "# [" + code + "]");
        assertSingleErrorAt(first.validate(null), "#", code);
        assertTrue(second.validate("").isEmpty(), description);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedNotNullOverloads")
    void givenAbstractGenericObjectAndMarkerFacadesWhenCallingSharedNotNullThenRetainsTypedChainingWithoutCasts(
            String description,
            Class<?>[] parameters
    ) throws IOException {
        String invocation = sharedNotNullInvocation(parameters.length);
        String source = builderInterfaceClientSource(
                "abstract static class GenericProbe<T, B extends Validator.NodeBuilder<T, B>>\n"
                        + "    extends Validator.AbstractNodeBuilder<T, B> {\n"
                        + "  final B add() { return " + invocation + "; }\n"
                        + "}\n"
                        + "abstract static class ObjectProbe<T> extends Validator.AbstractNodeBuilder<T, Validator.Builder<T>>\n"
                        + "    implements Validator.Builder<T> {\n"
                        + "  final Validator.Builder<T> add() {\n"
                        + "    return " + invocation
                        + ".field(\"value\", Function.identity(), value -> value.notNull());\n"
                        + "  }\n"
                        + "}\n"
                        + "interface Marker extends Validator.NodeBuilder<String, Marker> { Marker marker(); }\n"
                        + "abstract static class MarkerProbe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                        + "  final Marker add() { return " + invocation + ".marker(); }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");

        assertBuilderClientCompilation(source, true, description + " retains the facade type");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSharedNotNullClients")
    void givenAnInvalidSharedNotNullClientWhenCompilingThenRejectsOverridesAndFieldSelectionOnNodeOnlyFacades(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidSharedNotNullClients() {
        List<Arguments> cases = new ArrayList<>();
        for (int parameterCount = 0; parameterCount <= 2; parameterCount++) {
            String parameters = parameterCount == 0 ? ""
                    : parameterCount == 1 ? "String code" : "String code, String message";
            String invocation = sharedNotNullInvocation(parameterCount);
            String override = builderInterfaceClientSource(
                    "abstract static class Probe<T, B extends Validator.NodeBuilder<T, B>> extends Validator.AbstractNodeBuilder<T, B> {\n"
                            + "  @Override public B notNull(" + parameters + ") { return self(); }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            String selectorLeakage = builderInterfaceClientSource(
                    "interface Marker extends Validator.NodeBuilder<String, Marker> {}\n"
                            + "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                            + "  final void add() { " + invocation
                            + ".field(\"value\", Function.identity(), value -> {}); }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            cases.add(Arguments.of("notNull with " + parameterCount + " arguments cannot be overridden", override));
            cases.add(
                    Arguments.of(
                            "notNull with " + parameterCount + " arguments keeps field selection off node-only facades",
                            selectorLeakage
                    )
            );
        }
        return cases.stream();
    }

    private static Stream<Arguments> sharedNotNullOverloads() {
        return Stream.of(
                Arguments.of("notNull()", new Class<?>[0]),
                Arguments.of("notNull(code)", new Class<?>[] { String.class }),
                Arguments.of("notNull(code, message)", new Class<?>[] { String.class, String.class })
        );
    }

    private static Stream<Arguments> notNullOverloadScopes() {
        return Stream.of(0, 1, 2)
                .flatMap(
                        parameterCount -> Stream.of("root", "field", "guard", "option")
                                .map(scope -> Arguments.of(parameterCount, scope))
                );
    }

    private static Stream<Arguments> notNullOverloadNodeCases() {
        return Stream.of(0, 1, 2)
                .flatMap(
                        parameterCount -> Stream.of("root", "field", "guard", "option")
                                .flatMap(
                                        scope -> Stream.of(
                                                Arguments.of(parameterCount, scope, null),
                                                Arguments.of(parameterCount, scope, ""),
                                                Arguments.of(parameterCount, scope, "Ada")
                                        )
                                )
                );
    }

    private static String sharedNotNullInvocation(int parameterCount) {
        if (parameterCount == 0) {
            return "super.notNull()";
        }
        if (parameterCount == 1) {
            return "super.notNull(\"required\")";
        }
        if (parameterCount == 2) {
            return "super.notNull(\"required\", \"Required\")";
        }
        throw new AssertionError("Unknown notNull overload: " + parameterCount);
    }

    private static <T, B extends Validator.NodeBuilder<T, B>> B registerNotNullOverload(
            B rules,
            int parameterCount,
            String code,
            String message
    ) {
        if (parameterCount == 0) {
            return rules.notNull();
        }
        if (parameterCount == 1) {
            return rules.notNull(code);
        }
        if (parameterCount == 2) {
            return rules.notNull(code, message);
        }
        throw new AssertionError("Unknown notNull overload: " + parameterCount);
    }

    // P166-P173: finish shared operations and preserve facade types in
    // scopes/options.

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingSharedMethods")
    void givenARemainingCommonMethodWhenInspectingItsImplementationThenInheritsOnePublicFinalSelfTypedBody(
            String name,
            Class<?>[] parameters
    ) throws NoSuchMethodException {
        Method method = Validator.AbstractNodeBuilder.class.getDeclaredMethod(name, parameters);
        assertTrue(Modifier.isPublic(method.getModifiers()));
        assertTrue(Modifier.isFinal(method.getModifiers()));
        assertFalse(Modifier.isStatic(method.getModifiers()));
        assertFalse(Modifier.isAbstract(method.getModifiers()));
        assertEquals(Validator.AbstractNodeBuilder.class.getTypeParameters()[1], method.getGenericReturnType());
        for (Method declared : Validator.builder(String.class).getClass().getDeclaredMethods()) {
            if (!declared.isSynthetic()) {
                assertFalse(name.equals(declared.getName()) && Arrays.equals(parameters, declared.getParameterTypes()));
            }
        }
    }

    @Test
    void whenInspectingCompletedFacadesThenKeepsFieldSelectionOnlyOnTheObjectBuilderAndOnlyHooksOnTheMarkerBuilder() {
        Set<String> objectMethods = Arrays.stream(Validator.FieldSelection.class.getDeclaredMethods())
                .map(Method::getName)
                .collect(java.util.stream.Collectors.toSet());
        objectMethods.add("self");
        objectMethods.add("newScope");
        for (Method method : Validator.builder(String.class).getClass().getDeclaredMethods()) {
            if (!method.isSynthetic() && !Modifier.isPrivate(method.getModifiers())) {
                assertTrue(
                        objectMethods.contains(method.getName()),
                        method.toGenericString()
                );
            }
        }
        assertFalse(Validator.FieldSelection.class.isAssignableFrom(Marker.class));
        assertFalse(Validator.FieldSelection.class.isAssignableFrom(Validator.AbstractNodeBuilder.class));
        for (Method method : MarkerBuilder.class.getDeclaredMethods()) {
            if (!method.isSynthetic() && !Modifier.isPrivate(method.getModifiers())) {
                assertTrue(
                        Arrays.asList("marker", "self", "newScope").contains(method.getName()),
                        method.toGenericString()
                );
            }
        }
    }

    @Test
    void whenInspectingSharedCallbackContractsThenRetainsPecsAndTheCurrentFacadeType() throws NoSuchMethodException {
        Class<?> base = Validator.AbstractNodeBuilder.class;
        Type node = base.getTypeParameters()[0];
        Type self = base.getTypeParameters()[1];
        Method include = base.getDeclaredMethod("include", Validator.class);
        assertLowerBound(include.getGenericParameterTypes()[0], 0, node);
        Method custom = base.getDeclaredMethod("custom", BiConsumer.class);
        assertLowerBound(custom.getGenericParameterTypes()[0], 0, node);
        assertLowerBound(custom.getGenericParameterTypes()[0], 1, Validator.ErrorSink.class);
        Method guard = base.getDeclaredMethod("onlyIf", Predicate.class, Consumer.class);
        assertLowerBound(guard.getGenericParameterTypes()[0], 0, node);
        assertLowerBound(guard.getGenericParameterTypes()[1], 0, self);
        for (Class<?> contract : Arrays.asList(Validator.NodeBuilder.class, base)) {
            for (Method method : contract.getDeclaredMethods()) {
                if (!method.isSynthetic() && "anyOf".equals(method.getName())) {
                    Type callback = method.getGenericParameterTypes()[method.getParameterCount() - 1];
                    ParameterizedType consumer = (ParameterizedType) callback;
                    WildcardType accepted = (WildcardType) consumer.getActualTypeArguments()[0];
                    ParameterizedType options = (ParameterizedType) accepted.getLowerBounds()[0];
                    assertSame(Validator.AnyOfOptions.class, options.getRawType());
                    assertArrayEquals(contract.getTypeParameters(), options.getActualTypeArguments());
                }
            }
        }
    }

    @Test
    void whenInspectingAnyOfOptionsThenBindsOptionsToTheNodeFacadeAndKeepsItsFactoryAndBuildersPrivate()
            throws NoSuchMethodException {
        Class<?> options = Validator.AnyOfOptions.class;
        assertEquals(2, options.getTypeParameters().length);
        Type node = options.getTypeParameters()[0];
        Type self = options.getTypeParameters()[1];
        ParameterizedType bound = (ParameterizedType) options.getTypeParameters()[1].getBounds()[0];
        assertSame(Validator.NodeBuilder.class, bound.getRawType());
        assertArrayEquals(new Type[] { node, self }, bound.getActualTypeArguments());
        Method option = options.getMethod("option", Consumer.class);
        assertLowerBound(option.getGenericParameterTypes()[0], 0, self);
        ParameterizedType returned = (ParameterizedType) option.getGenericReturnType();
        assertSame(options, returned.getRawType());
        assertArrayEquals(new Type[] { node, self }, returned.getActualTypeArguments());
        Arrays.stream(options.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .forEach(constructor -> assertTrue(Modifier.isPrivate(constructor.getModifiers())));
        List<Field> factories = Arrays.stream(options.getDeclaredFields())
                .filter(field -> Supplier.class.equals(field.getType()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, factories.size());
        Field factory = factories.get(0);
        assertTrue(Modifier.isPrivate(factory.getModifiers()));
        assertTrue(Modifier.isFinal(factory.getModifiers()));
        WildcardType produced = (WildcardType) ((ParameterizedType) factory.getGenericType())
                .getActualTypeArguments()[0];
        assertArrayEquals(new Type[] { self }, produced.getUpperBounds());
        List<Field> lists = Arrays.stream(options.getDeclaredFields())
                .filter(field -> List.class.isAssignableFrom(field.getType()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, lists.size());
        assertTrue(Modifier.isPrivate(lists.get(0).getModifiers()));
        assertArrayEquals(
                new Type[] { self },
                ((ParameterizedType) lists.get(0).getGenericType()).getActualTypeArguments()
        );
        assertEquals(0, options.getConstructors().length);
    }

    @ParameterizedTest
    @ValueSource(strings = { "FieldValidationConditionBuilder", "ConditionalValidationConditionBuilder" })
    void givenAConfiguredChildHolderWhenInspectingItsStateThenRetainsAPrivateNodeContractUntilOuterBuild(String name) {
        Class<?> holder = Arrays.stream(Validator.class.getDeclaredClasses())
                .filter(type -> name.equals(type.getSimpleName()))
                .findFirst()
                .get();
        List<Field> children = Arrays.stream(holder.getDeclaredFields())
                .filter(field -> Validator.NodeBuilder.class.isAssignableFrom(field.getType()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, children.size());
        Field child = children.get(0);
        assertSame(Validator.NodeBuilder.class, child.getType());
        assertTrue(Modifier.isPrivate(child.getModifiers()));
        ParameterizedType type = (ParameterizedType) child.getGenericType();
        Type expected = holder.getTypeParameters()["FieldValidationConditionBuilder".equals(name) ? 1 : 0];
        assertEquals(expected, type.getActualTypeArguments()[0]);
        assertTrue(type.getActualTypeArguments()[1] instanceof WildcardType);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenASupertypeValidatorIncludedOnAMarkerFacadeWhenValidatingNullThenPreservesChainingRebasingAndSnapshots(
            boolean fieldScope
    ) {
        AtomicReference<Object> observed = new AtomicReference<>(new Object());
        Validator<Object> shared = Validator.builder(Object.class).rule("shared.invalid", "Shared message", value -> {
            observed.set(value);
            return false;
        }).build();
        MarkerBuilder root = new MarkerBuilder();
        assertSame(root, root.include(shared).marker());
        assertEquals(1, root.markerCalls);
        Validator<String> first = root.build();
        root.rule("unbuilt", value -> false);
        String path = fieldScope ? "#.name" : "#";

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(first, fieldScope, null),
                path,
                "shared.invalid"
        );

        assertAddedMetadata(error, path, "shared.invalid", "Shared message", Collections.emptyMap());
        assertNull(observed.get());
        assertMarkerScopes(root, 1);
    }

    @ParameterizedTest(name = "{0}, field={1}")
    @MethodSource("markerCustomOutcomes")
    void givenACustomCallbackOnAMarkerFacadeWhenItReturnsOrThrowsThenPreservesReportsShallowAttributesAndSinkExpiry(
            String outcome,
            boolean fieldScope
    ) {
        MarkerBuilder root = new MarkerBuilder();
        AtomicReference<Validator.ErrorSink> sink = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> target = new AtomicReference<>();
        AtomicInteger callbacks = new AtomicInteger();
        List<String> nestedValue = new ArrayList<>(Collections.singletonList("original"));
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("value", nestedValue);
        RuntimeException failure = new IllegalStateException("Custom marker failure");
        AssertionError fatal = new AssertionError("Fatal marker callback");
        assertSame(root, root.custom((value, errors) -> {
            callbacks.incrementAndGet();
            assertNull(value);
            sink.set(errors);
            target.set(errors.field("detail").atIndex(2));
            target.get().add("detail.invalid", "Detail message", attributes);
            attributes.clear();
            if ("runtime".equals(outcome)) {
                throw failure;
            }
            if ("jvm".equals(outcome)) {
                throw fatal;
            }
        }).marker());
        root.rule("outside.invalid", value -> false);
        Validator<String> validator = root.build();
        assertEquals(0, callbacks.get());
        String path = fieldScope ? "#.name" : "#";
        if ("jvm".equals(outcome)) {
            assertSame(
                    fatal,
                    assertThrows(AssertionError.class, () -> validateAtRootOrNameField(validator, fieldScope, null))
            );
        } else {
            List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, null);
            if ("runtime".equals(outcome)) {
                assertErrorsAt(
                        errors,
                        path + ".detail[2] [detail.invalid]",
                        path + " [outside.invalid]",
                        path + " [validation.executionFailed]"
                );
                ValidationError execution = errors.stream()
                        .filter(error -> "validation.executionFailed".equals(error.getCode()))
                        .findFirst()
                        .get();
                assertExceptionDetails(execution, failure.getClass(), "Custom marker failure");
            } else {
                assertErrorsAt(errors, path + ".detail[2] [detail.invalid]", path + " [outside.invalid]");
            }
            ValidationError detail = errors.stream()
                    .filter(error -> "detail.invalid".equals(error.getCode()))
                    .findFirst()
                    .get();
            assertSame(nestedValue, detail.getAttributes().get("value"));
            nestedValue.add("changed");
            assertEquals(2, ((List<?>) detail.getAttributes().get("value")).size());
            assertImmutableAttributes(detail);
        }
        assertEquals(1, callbacks.get());
        assertExpiredSinkOperations(sink.get());
        assertExpiredSinkOperations(target.get());
        assertMarkerScopes(root, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "include", "custom", "guardPredicate", "guardCallback", "anyOfCallback" })
    void givenNullConfigurationOnAMarkerFacadeWhenRegisteringThenRejectsBeforeCreatingScopesOrRunningCallbacks(
            String operation
    ) {
        MarkerBuilder root = new MarkerBuilder();
        AtomicInteger callbacks = new AtomicInteger();
        assertThrows(RuntimeException.class, () -> {
            switch (operation) {
                case "include":
                    root.include(null);
                    break;
                case "custom":
                    root.custom(null);
                    break;
                case "guardPredicate":
                    root.onlyIf(null, child -> callbacks.incrementAndGet());
                    break;
                case "guardCallback":
                    root.onlyIf(value -> true, null);
                    break;
                case "anyOfCallback":
                    root.anyOf(null);
                    break;
                default:
                    throw new AssertionError(operation);
            }
        });
        assertEquals(0, callbacks.get());
        assertMarkerScopes(root, 1);
        assertTrue(root.build().validate(null).isEmpty());
    }

    @ParameterizedTest(name = "{0}, input={1}")
    @MethodSource("markerGuardOutcomes")
    void givenATypedMarkerGuardWhenValidatingThenCreatesOneFreshScopeAtRegistrationAndPreservesGuardOutcomes(
            String outcome,
            String input
    ) {
        MarkerBuilder root = new MarkerBuilder();
        AtomicReference<Marker> captured = new AtomicReference<>();
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger guards = new AtomicInteger();
        AssertionError fatal = new AssertionError("Fatal marker guard");
        assertSame(root, root.onlyIf(value -> {
            guards.incrementAndGet();
            if ("runtime".equals(outcome)) {
                throw new IllegalStateException("Marker guard failed");
            }
            if ("jvm".equals(outcome)) {
                throw fatal;
            }
            return "true".equals(outcome);
        }, child -> {
            configurations.incrementAndGet();
            captured.set(child.marker().rule("guarded.invalid", value -> false));
            assertNotSame(root, child);
        }).marker());
        root.rule("outside.invalid", value -> false);
        assertMarkerScopes(root, 2);
        assertEquals(1, configurations.get());
        assertEquals(0, guards.get());
        Validator<String> validator = root.build();
        root.build();
        if ("jvm".equals(outcome)) {
            assertSame(fatal, assertThrows(AssertionError.class, () -> validator.validate(input)));
        } else {
            List<ValidationError> errors = validator.validate(input);
            if ("true".equals(outcome)) {
                assertErrorsAt(errors, "# [guarded.invalid]", "# [outside.invalid]");
            } else if ("false".equals(outcome)) {
                assertErrorsAt(errors, "# [outside.invalid]");
            } else {
                assertErrorsAt(errors, "# [validation.executionFailed]", "# [outside.invalid]");
                ValidationError execution = errors.stream()
                        .filter(error -> "validation.executionFailed".equals(error.getCode()))
                        .findFirst()
                        .get();
                assertExceptionDetails(execution, IllegalStateException.class, "Marker guard failed");
            }
        }
        assertNotNull(captured.get());
        assertEquals(1, guards.get());
        assertEquals(1, configurations.get());
        assertMarkerScopes(root, 2);
    }

    @ParameterizedTest
    @ValueSource(strings = { "guard", "option" })
    void givenAScopeFactoryFailureWhenConfiguringThenPropagatesItAndLeavesTheParentConfigurationIntact(
            String operation
    ) {
        MarkerBuilder root = new MarkerBuilder();
        RuntimeException failure = new IllegalStateException("Scope factory failed");
        root.state.factoryFailure = failure;
        AtomicInteger callbacks = new AtomicInteger();
        assertSame(failure, assertThrows(RuntimeException.class, () -> {
            if ("guard".equals(operation)) {
                root.onlyIf(value -> true, child -> callbacks.incrementAndGet());
            } else {
                root.anyOf(options -> options.option(child -> callbacks.incrementAndGet()));
            }
        }));
        assertEquals(1, root.state.factoryCalls.get());
        assertEquals(0, callbacks.get());
        assertTrue(root.build().validate(null).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = { "guard", "option", "alternatives" })
    void givenAConfigurationCallbackFailureWhenRegisteringMarkerScopesThenPropagatesItWithoutRegisteringAPartialCondition(
            String operation
    ) {
        MarkerBuilder root = new MarkerBuilder();
        RuntimeException failure = new IllegalArgumentException("Configuration failed");
        assertSame(failure, assertThrows(RuntimeException.class, () -> {
            if ("guard".equals(operation)) {
                root.onlyIf(value -> true, child -> {
                    child.marker();
                    throw failure;
                });
            } else if ("option".equals(operation)) {
                root.anyOf(options -> options.option(child -> {
                    child.marker();
                    throw failure;
                }));
            } else {
                root.anyOf(options -> {
                    options.option(Marker::marker);
                    throw failure;
                });
            }
        }));
        assertTrue(root.build().validate(null).isEmpty());
        assertMarkerScopes(root, 2);
    }

    @ParameterizedTest(name = "overload={0}, outcome={1}, field={2}")
    @MethodSource("markerAlternativeOutcomes")
    void givenTypedMarkerAlternativesWhenValidatingThenUsesOrderedSuccessOnlyStoppingAndOneOuterErrorWithRebasedDiagnostics(
            int overload,
            String outcome,
            boolean fieldScope
    ) {
        MarkerBuilder root = new MarkerBuilder();
        AtomicInteger callbacks = new AtomicInteger();
        List<Integer> evaluated = new ArrayList<>();
        boolean succeeds = outcome.endsWith("success");
        boolean runtime = outcome.startsWith("runtime");
        assertSame(root, registerAnyOf(root, overload, options -> {
            for (int index = 0; index < 3; index++) {
                final int branchIndex = index;
                assertSame(options, options.option(child -> {
                    callbacks.incrementAndGet();
                    assertNotSame(root, child);
                    child.marker().rule("branch." + branchIndex, "Branch " + branchIndex, value -> {
                        assertNull(value);
                        evaluated.add(branchIndex);
                        if (runtime && branchIndex == 0) {
                            throw new IllegalStateException("Marker option failed");
                        }
                        return succeeds && branchIndex == 1;
                    });
                }));
            }
        }).marker());
        assertEquals(3, callbacks.get());
        assertTrue(evaluated.isEmpty());
        assertMarkerScopes(root, 4);
        Validator<String> validator = root.build();
        root.build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, null);

        assertEquals(succeeds ? Arrays.asList(0, 1) : Arrays.asList(0, 1, 2), evaluated);
        if (succeeds) {
            assertTrue(errors.isEmpty(), "A success discards ordinary and execution-failure option diagnostics");
        } else {
            String path = fieldScope ? "#.name" : "#";
            String code = overload == 2 ? "anyOf.unsatisfied" : "choice.invalid";
            String message = overload == 0 ? "Choose a valid alternative"
                    : "At least one alternative must be satisfied";
            ValidationError error = assertSingleErrorAt(errors, path, code);
            assertEquals(message, error.getMessage());
            assertAnyOfOptionIndexes(error, 0, 1, 2);
            for (int index = 0; index < 3; index++) {
                List<ValidationError> branch = anyOfOptionErrors(error, index);
                if (runtime && index == 0) {
                    ValidationError execution = assertSingleErrorAt(branch, path, "validation.executionFailed");
                    assertExceptionDetails(execution, IllegalStateException.class, "Marker option failed");
                } else {
                    ValidationError ordinary = assertSingleErrorAt(branch, path, "branch." + index);
                    assertAddedMetadata(ordinary, path, "branch." + index, "Branch " + index, Collections.emptyMap());
                }
            }
            assertAnyOfDiagnosticsImmutable(error);
        }
        assertEquals(3, callbacks.get());
        assertMarkerScopes(root, 4);
        for (MarkerBuilder child : root.state.instances) {
            assertEquals(1, child.markerCalls);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenANullOptionConsumerWhenRegisteringThenRejectsItBeforeCallingTheMarkerScopeFactory(int overload) {
        MarkerBuilder root = new MarkerBuilder();
        AtomicInteger accepted = new AtomicInteger();
        registerAnyOf(root, overload, options -> {
            assertThrows(RuntimeException.class, () -> options.option(null));
            assertEquals(0, root.state.factoryCalls.get());
            assertSame(options, options.option(child -> {
                accepted.incrementAndGet();
                child.marker();
            }));
        });

        assertTrue(root.build().validate(null).isEmpty());
        assertEquals(1, accepted.get());
        assertMarkerScopes(root, 2);
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenNoMarkerAlternativesWhenBuildingThenRejectsTheTemplateWithoutCreatingAnOptionScope(int overload) {
        MarkerBuilder root = new MarkerBuilder();
        registerAnyOf(root, overload, options -> {
        });

        assertThrows(RuntimeException.class, root::build);
        assertMarkerScopes(root, 1);
    }

    @Test
    void givenMarkerScopesNestedThroughGuardsAndAlternativesWhenBuildersChangeThenEachOuterBuildTakesARecursiveSnapshot() {
        MarkerBuilder root = new MarkerBuilder();
        AtomicReference<Marker> leaf = new AtomicReference<>();
        AtomicInteger callbacks = new AtomicInteger();
        root.onlyIf(value -> true, guarded -> {
            callbacks.incrementAndGet();
            guarded.marker().anyOf(options -> options.option(branch -> {
                callbacks.incrementAndGet();
                branch.marker().onlyIf(value -> true, inner -> {
                    callbacks.incrementAndGet();
                    leaf.set(inner.marker().rule("original", value -> false));
                });
            }));
        });
        leaf.get().rule("before", value -> false);
        Validator<String> first = root.build();
        leaf.get().rule("after", value -> false);
        Validator<String> second = root.build();
        leaf.get().rule("unbuilt", value -> false);

        ValidationError firstError = assertSingleErrorAt(
                validateAtRootOrNameField(first, true, null),
                "#.name",
                "anyOf.unsatisfied"
        );
        ValidationError secondError = assertSingleErrorAt(
                validateAtRootOrNameField(second, true, null),
                "#.name",
                "anyOf.unsatisfied"
        );
        assertErrorsAt(anyOfOptionErrors(firstError, 0), "#.name [original]", "#.name [before]");
        assertErrorsAt(anyOfOptionErrors(secondError, 0), "#.name [original]", "#.name [before]", "#.name [after]");
        assertEquals(3, callbacks.get());
        assertMarkerScopes(root, 4);
        assertNoConfigurationState(first);
        assertNoConfigurationState(second);
        Validator<Person> nested = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(first))
                .build();
        assertNoConfigurationState(nested);
    }

    @Test
    void givenRetainedTypedOptionsAndAnInitiallyEmptyFallbackWhenTheyChangeAcrossBuildsThenEarlierSnapshotsKeepTheirBranches() {
        MarkerBuilder root = new MarkerBuilder();
        AtomicReference<Validator.AnyOfOptions<String, Marker>> retained = new AtomicReference<>();
        AtomicReference<Marker> fallback = new AtomicReference<>();
        root.anyOf(options -> {
            retained.set(options);
            options.option(branch -> branch.marker().rule("original", value -> false));
        });
        Validator<String> first = root.build();
        assertSame(retained.get(), retained.get().option(branch -> fallback.set(branch.marker())));
        Validator<String> second = root.build();
        fallback.get().rule("fallback.after", value -> false);
        Validator<String> third = root.build();

        ValidationError firstError = assertSingleErrorAt(first.validate(null), "#", "anyOf.unsatisfied");
        assertAnyOfOptionIndexes(firstError, 0);
        assertErrorsAt(anyOfOptionErrors(firstError, 0), "# [original]");
        assertTrue(second.validate(null).isEmpty());
        ValidationError thirdError = assertSingleErrorAt(third.validate(null), "#", "anyOf.unsatisfied");
        assertAnyOfOptionIndexes(thirdError, 0, 1);
        assertErrorsAt(anyOfOptionErrors(thirdError, 1), "# [fallback.after]");
        assertTrue(second.validate(null).isEmpty());
        assertMarkerScopes(root, 3);
    }

    @Test
    void givenAnInvalidUnreachableMarkerOptionWhenTheInnerOptionsAreRepairedThenBuildRetriesKeepTheFullConfiguration() {
        MarkerBuilder root = new MarkerBuilder();
        AtomicReference<Validator.AnyOfOptions<String, Marker>> repairable = new AtomicReference<>();
        root.rule("outside.invalid", value -> false);
        Validator<String> original = root.build();
        root.anyOf(
                options -> options.option(Marker::marker)
                        .option(branch -> branch.marker().anyOf(repairable::set))
        );
        assertThrows(RuntimeException.class, root::build);
        assertThrows(RuntimeException.class, root::build);
        assertMarkerScopes(root, 3);
        repairable.get().option(Marker::marker);

        Validator<String> repaired = root.build();
        root.build();

        assertSingleErrorAt(repaired.validate(null), "#", "outside.invalid");
        assertSingleErrorAt(original.validate(null), "#", "outside.invalid");
        assertMarkerScopes(root, 4);
    }

    @Test
    void givenAMarkerBuilderWhenConstructingItThenNeverCallsOverridableHooksBeforeItsContextIsInitialized() {
        MarkerBuilder root = assertDoesNotThrow(() -> {
            return new MarkerBuilder();
        });

        assertMarkerScopes(root, 1);
        assertSame(root, root.self());
    }

    @Test
    void givenAComposedMarkerTemplateWhenValidatingConcurrentlyThenKeepsResultsSinksAndGuardedAlternativeStateIsolated()
            throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(4);
        MarkerBuilder root = new MarkerBuilder();
        Validator<Object> shared = Validator.builder(Object.class).notNull("present.required").build();
        root.rule(value -> {
            awaitConcurrentValidation(barrier);
            return true;
        })
                .include(shared)
                .custom(
                        (value, errors) -> errors.field("length")
                                .add(
                                        "custom.invalid",
                                        "Custom",
                                        Collections.singletonMap("length", value == null ? -1 : value.length())
                                )
                )
                .onlyIf(
                        value -> value != null && value.isEmpty(),
                        guarded -> guarded.marker().rule("empty.invalid", value -> false)
                )
                .anyOf(options -> options.option(branch -> branch.marker().rule(value -> {
                    if ("boom".equals(value)) {
                        throw new IllegalStateException("Recoverable branch failure");
                    }
                    return value == null;
                })).option(branch -> branch.marker().rule(value -> value != null && !value.isEmpty())))
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                });
        Validator<String> validator = root.build();
        assertMarkerScopes(root, 4);

        assertNoConfigurationState(validator);
        assertConcurrentResults(
                validator,
                Arrays.asList(null, "", "Ada", "boom"),
                new String[][] {
                        { "# [present.required]", "#.length [custom.invalid]" },
                        { "#.length [custom.invalid]", "# [empty.invalid]", "# [anyOf.unsatisfied]" },
                        { "#.length [custom.invalid]" },
                        { "#.length [custom.invalid]" }
                },
                (value, errors) -> {
                    ValidationError custom = errors.stream()
                            .filter(error -> "custom.invalid".equals(error.getCode()))
                            .findFirst()
                            .get();
                    assertEquals(
                            Collections.singletonMap("length", value == null ? -1 : value.length()),
                            custom.getAttributes()
                    );
                    if ("".equals(value)) {
                        ValidationError choice = errors.stream()
                                .filter(error -> "anyOf.unsatisfied".equals(error.getCode()))
                                .findFirst()
                                .get();
                        assertAnyOfDiagnosticsImmutable(choice);
                    }
                }
        );
        assertMarkerScopes(root, 4);
    }

    @Test
    void givenPublicFacadeContractsAndBroaderCallbacksWhenCompilingThenRetainsNodeAndScopeTypesWithoutAnImplementationBound()
            throws IOException {
        String source = builderInterfaceClientSource(
                "interface Marker extends Validator.NodeBuilder<String, Marker> { Marker marker(); }\n"
                        + "static <T, B extends Validator.NodeBuilder<T, B>> B configure(B node, Validator<? super T> shared,\n"
                        + "    Predicate<? super T> condition, BiConsumer<? super T, ? super Validator.ErrorSink> custom,\n"
                        + "    Consumer<? super B> guarded, Consumer<? super Validator.AnyOfOptions<T, B>> options) {\n"
                        + "  return node.include(shared).custom(custom).onlyIf(condition, guarded)\n"
                        + "      .anyOf(options).anyOf(\"code\", options).anyOf(\"code\", \"Message\", options);\n"
                        + "}\n"
                        + "static Marker use(Marker node) {\n"
                        + "  Consumer<Validator.NodeBuilder<String, Marker>> guarded = scope -> scope.notNull();\n"
                        + "  Consumer<Object> options = ignored -> {};\n"
                        + "  BiConsumer<Object, Object> custom = (value, errors) -> {};\n"
                        + "  return configure(node, Validator.builder(Object.class).build(), value -> true, custom, guarded, options).marker();\n"
                        + "}\n"
                        + "static Validator.AnyOfOptions<String, Marker> add(Validator.AnyOfOptions<String, Marker> options) {\n"
                        + "  return options.option(child -> child.marker().onlyIf(value -> true, inner -> inner.marker()));\n"
                        + "}\n"
        );

        assertBuilderClientCompilation(source, true, "Public composition uses only the node and facade contracts");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCompletedFacadeClients")
    void givenAnInvalidCompletedFacadeClientWhenCompilingThenRejectsWrongNodeOrFacadeTypesAndImplementationOverrides(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> remainingSharedMethods() {
        return Stream.of(
                Arguments.of("include", new Class<?>[] { Validator.class }),
                Arguments.of("custom", new Class<?>[] { BiConsumer.class }),
                Arguments.of("onlyIf", new Class<?>[] { Predicate.class, Consumer.class }),
                Arguments.of("anyOf", new Class<?>[] { Consumer.class }),
                Arguments.of("anyOf", new Class<?>[] { String.class, Consumer.class }),
                Arguments.of("anyOf", new Class<?>[] { String.class, String.class, Consumer.class })
        );
    }

    private static Stream<Arguments> markerCustomOutcomes() {
        return Stream.of("return", "runtime", "jvm")
                .flatMap(outcome -> Stream.of(Arguments.of(outcome, false), Arguments.of(outcome, true)));
    }

    private static Stream<Arguments> markerGuardOutcomes() {
        return Stream.of("true", "false", "runtime", "jvm")
                .flatMap(outcome -> Stream.of(Arguments.of(outcome, null), Arguments.of(outcome, "Ada")));
    }

    private static Stream<Arguments> markerAlternativeOutcomes() {
        return Stream.of(0, 1, 2)
                .flatMap(
                        overload -> Stream.of("ordinary.fail", "ordinary.success", "runtime.fail", "runtime.success")
                                .flatMap(
                                        outcome -> Stream.of(
                                                Arguments.of(overload, outcome, false),
                                                Arguments.of(overload, outcome, true)
                                        )
                                )
                );
    }

    private static Stream<Arguments> invalidCompletedFacadeClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidCompletedClient(
                cases,
                "inclusion rejects an unrelated validator",
                "node.include(Validator.builder(Integer.class).build());"
        );
        addInvalidCompletedClient(
                cases,
                "inclusion rejects a narrower validator",
                "Validator.builder(Object.class).include(Validator.builder(String.class).build());"
        );
        addInvalidCompletedClient(
                cases,
                "custom callbacks retain the node type",
                "BiConsumer<Integer, Validator.ErrorSink> bad = (value, errors) -> {}; node.custom(bad);"
        );
        addInvalidCompletedClient(
                cases,
                "guard predicates retain the node type",
                "Predicate<Integer> bad = value -> true; node.onlyIf(bad, child -> child.marker());"
        );
        addInvalidCompletedClient(
                cases,
                "guards retain the current facade",
                "Consumer<Validator.Builder<String>> bad = child -> {}; node.onlyIf(value -> true, bad);"
        );
        addInvalidCompletedClient(
                cases,
                "alternative callbacks retain the current facade",
                "Consumer<Validator.AnyOfOptions<String, Validator.Builder<String>>> bad = options -> {}; node.anyOf(bad);"
        );
        addInvalidCompletedClient(
                cases,
                "option callbacks retain the current facade",
                "Validator.AnyOfOptions<String, Marker> options = null; Consumer<Validator.Builder<String>> bad = child -> {}; options.option(bad);"
        );
        addInvalidCompletedClient(
                cases,
                "option bounds bind the facade to the node type",
                "Validator.AnyOfOptions<String, Validator.Builder<Integer>> bad = null;"
        );
        addInvalidCompletedClient(
                cases,
                "composition does not add selectors to node-only facades",
                "node.include(Validator.builder(Object.class).build()).field(\"child\", Function.identity(), child -> {});"
        );
        addInvalidCompletedClient(
                cases,
                "generic fields still supply the generic object facade",
                "Validator.builder(Person.class).field(\"name\", Person::getName, child -> child.marker());"
        );
        addInvalidCompletedClient(
                cases,
                "callers cannot construct options with their own factory",
                "new Validator.AnyOfOptions<String, Marker>(() -> node);"
        );
        String wrongFactory = builderInterfaceClientSource(
                "interface Marker extends Validator.NodeBuilder<String, Marker> {}\n"
                        + "abstract static class Probe extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {\n"
                        + "  @Override protected Marker newScope() { return Validator.builder(String.class); }\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        cases.add(Arguments.of("scope factories cannot return another facade for the same node type", wrongFactory));
        String[][] overrides = {
                { "include", "Validator<? super T> validator" },
                { "custom", "BiConsumer<? super T, ? super Validator.ErrorSink> callback" },
                { "onlyIf", "Predicate<? super T> condition, Consumer<? super B> rules" },
                { "anyOf", "Consumer<? super Validator.AnyOfOptions<T, B>> options" },
                { "anyOf", "String code, Consumer<? super Validator.AnyOfOptions<T, B>> options" },
                { "anyOf", "String code, String message, Consumer<? super Validator.AnyOfOptions<T, B>> options" }
        };
        for (String[] signature : overrides) {
            String source = builderInterfaceClientSource(
                    "abstract static class Probe<T, B extends Validator.NodeBuilder<T, B>> extends Validator.AbstractNodeBuilder<T, B> {\n"
                            + "  @Override public B " + signature[0] + "(" + signature[1] + ") { return self(); }\n"
                            + "}\n"
            ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
            cases.add(
                    Arguments.of(
                            "shared implementation cannot be overridden: " + signature[0] + "(" + signature[1] + ")",
                            source
                    )
            );
        }
        return cases.stream();
    }

    private static void addInvalidCompletedClient(List<Arguments> cases, String description, String statements) {
        cases.add(
                Arguments.of(
                        description,
                        builderInterfaceClientSource(
                                "interface Marker extends Validator.NodeBuilder<String, Marker> { Marker marker(); }\n"
                                        + "static void configure(Marker node) { " + statements + " }\n"
                        )
                )
        );
    }

    private static void assertLowerBound(Type generic, int argument, Type expected) {
        ParameterizedType parameterized = (ParameterizedType) generic;
        WildcardType accepted = (WildcardType) parameterized.getActualTypeArguments()[argument];
        assertArrayEquals(new Type[] { expected }, accepted.getLowerBounds());
    }

    private static void assertNoConfigurationState(Object root) {
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        assertNoConfigurationState(root, visited);
    }

    private static void assertNoConfigurationState(Object value, Set<Object> visited) {
        if (value == null || !visited.add(value)) {
            return;
        }
        assertFalse(
                value instanceof Validator.NodeBuilder<?, ?>,
                "Built templates must not retain mutable node builders"
        );
        assertFalse(
                value instanceof Validator.AnyOfOptions<?, ?>,
                "Built templates must not retain option configuration"
        );
        if (value instanceof Collection<?>) {
            for (Object child : (Collection<?>) value) {
                assertNoConfigurationState(child, visited);
            }
            return;
        }
        Class<?> type = value.getClass();
        // Framework callbacks must not capture builders either. Application
        // callbacks remain outside the framework-owned object graph.
        if (type != Validator.class && !type.getName().startsWith(Validator.class.getName() + "$")) {
            return;
        }
        assertNotEquals(
                "BuilderEngine",
                type.getSimpleName(),
                "Built templates must not retain their configuration engine"
        );
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertFalse(
                    Supplier.class.isAssignableFrom(field.getType()),
                    "Built conditions must not retain scope factories"
            );
            field.setAccessible(true);
            Object child = assertDoesNotThrow(() -> field.get(value));
            assertNoConfigurationState(child, visited);
        }
    }

    private static void assertMarkerScopes(MarkerBuilder root, int expected) {
        assertEquals(expected, root.state.instances.size());
        assertEquals(expected - 1, root.state.factoryCalls.get(), "Scope creation happens only during registration");
        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (MarkerBuilder scope : root.state.instances) {
            assertTrue(distinct.add(scope), "Each factory call must return a fresh facade");
            assertSame(root.getClass(), scope.getClass());
            assertSame(root.state, scope.state, "Same-kind scopes retain the required factory context");
        }
    }

    private interface Marker extends Validator.NodeBuilder<String, Marker> {
        Marker marker();
    }

    private static final class MarkerState {
        private final List<MarkerBuilder> instances = new ArrayList<>();

        private final AtomicInteger factoryCalls = new AtomicInteger();

        private RuntimeException factoryFailure;
    }

    private static final class MarkerBuilder extends Validator.AbstractNodeBuilder<String, Marker> implements Marker {
        private final MarkerState state;

        private int markerCalls;

        private MarkerBuilder() {
            this(new MarkerState());
        }

        private MarkerBuilder(MarkerState state) {
            this.state = Objects.requireNonNull(state);
            state.instances.add(this);
        }

        @Override
        protected Marker self() {
            requireInitializedState();
            return this;
        }

        @Override
        protected Marker newScope() {
            requireInitializedState();
            state.factoryCalls.incrementAndGet();
            if (state.factoryFailure != null) {
                throw state.factoryFailure;
            }
            return new MarkerBuilder(state);
        }

        @Override
        public Marker marker() {
            markerCalls++;
            return this;
        }

        private void requireInitializedState() {
            if (state == null) {
                throw new AssertionError("Builder hooks must not run before subclass construction completes");
            }
        }
    }

    // P026: select a String node with its own facade and the shared node
    // operations.

    @Test
    void whenInspectingStringFieldThenDeclaresAPecsSelectorOnFieldSelectionAndKeepsScalarBuildersFreeOfSelectors()
            throws NoSuchMethodException {
        Method selector = Validator.Builder.class
                .getMethod("stringField", String.class, Function.class, Consumer.class);
        assertSame(Validator.FieldSelection.class, selector.getDeclaringClass());
        assertEquals(Validator.FieldSelection.class.getTypeParameters()[1], selector.getGenericReturnType());
        assertLowerBound(
                selector.getGenericParameterTypes()[1],
                0,
                Validator.FieldSelection.class.getTypeParameters()[0]
        );
        ParameterizedType extractor = (ParameterizedType) selector.getGenericParameterTypes()[1];
        WildcardType result = assertInstanceOf(
                WildcardType.class,
                extractor.getActualTypeArguments()[1],
                "The String extractor must accept producer types through ? extends String"
        );
        assertArrayEquals(new Type[] { String.class }, result.getUpperBounds());
        assertLowerBound(selector.getGenericParameterTypes()[2], 0, Validator.StringValidatorBuilder.class);
        assertTrue(Validator.StringValidatorBuilder.class.isInterface());
        assertTrue(Modifier.isPublic(Validator.StringValidatorBuilder.class.getModifiers()));
        assertTrue(Validator.NodeBuilder.class.isAssignableFrom(Validator.StringValidatorBuilder.class));
        assertFalse(Validator.FieldSelection.class.isAssignableFrom(Validator.StringValidatorBuilder.class));
        for (
            Class<?> type : Arrays.asList(
                    Validator.NodeBuilder.class,
                    Validator.AbstractNodeBuilder.class,
                    Validator.StringValidatorBuilder.class
            )
        ) {
            assertThrows(
                    NoSuchMethodException.class,
                    () -> type.getMethod("stringField", String.class, Function.class, Consumer.class)
            );
            assertThrows(
                    NoSuchMethodException.class,
                    () -> type.getMethod("field", String.class, Function.class, Consumer.class)
            );
        }
    }

    @Test
    void givenAStringFieldCallbackWhenInspectingItsBuilderThenUsesAPrivateFinalImplementationAndInheritsEveryCommonMethod()
            throws NoSuchMethodException {
        AtomicReference<Validator.StringValidatorBuilder> captured = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class);
        assertSame(parent, parent.stringField("name", Person::getName, captured::set));
        Validator.StringValidatorBuilder child = captured.get();
        assertNotNull(child);
        assertNotSame(parent, child);
        Class<?> implementation = child.getClass();
        assertTrue(Modifier.isPrivate(implementation.getModifiers()));
        assertTrue(Modifier.isFinal(implementation.getModifiers()));
        assertTrue(Validator.AbstractNodeBuilder.class.isAssignableFrom(implementation));
        for (Method method : Validator.NodeBuilder.class.getMethods()) {
            assertSame(
                    Validator.AbstractNodeBuilder.class,
                    implementation.getMethod(method.getName(), method.getParameterTypes()).getDeclaringClass(),
                    method.toGenericString()
            );
        }
        assertFalse(
                Validator.StringValidatorBuilder.class.isInstance(Validator.builder(String.class)),
                "The generic root factory keeps its existing object-builder contract"
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "\t\r\n", "\u2003", "\u3000", "first.name", "name[0]", "name]", "#", "a#b" })
    void givenAnInvalidStringFieldNameWhenRegisteringThenRejectsBeforeCallbacksAndLeavesExistingRulesIntact(
            String name
    ) {
        AtomicInteger callbacks = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class).rule("existing", person -> false);

        assertThrows(RuntimeException.class, () -> parent.stringField(name, person -> {
            extractions.incrementAndGet();
            return person.getName();
        }, child -> callbacks.incrementAndGet()));

        assertEquals(0, callbacks.get());
        assertEquals(0, extractions.get());
        assertSingleErrorAt(parent.build().validate(new Person()), "#", "existing");
    }

    @Test
    void givenANullStringExtractorWhenRegisteringThenRejectsBeforeConfiguringTheChild() {
        AtomicInteger callbacks = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        assertThrows(
                RuntimeException.class,
                () -> parent.stringField("name", null, child -> callbacks.incrementAndGet())
        );

        assertEquals(0, callbacks.get());
        assertTrue(parent.build().validate(new Person()).isEmpty());
    }

    @Test
    void givenANullStringRulesCallbackWhenRegisteringThenRejectsWithoutExecutingTheExtractor() {
        AtomicInteger extractions = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        assertThrows(RuntimeException.class, () -> parent.stringField("name", person -> {
            extractions.incrementAndGet();
            return person.getName();
        }, null));

        assertEquals(0, extractions.get());
        assertTrue(parent.build().validate(new Person()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenAStringConfigurationCallbackThatThrowsWhenRegisteringThenPropagatesTheSameFailureWithoutAttachingTheChild(
            boolean fatal
    ) {
        RuntimeException failure = new IllegalStateException("String configuration failed");
        AssertionError error = new AssertionError("Fatal String configuration");
        AtomicInteger callbacks = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class).rule("existing", person -> false);

        Throwable thrown = assertThrows(Throwable.class, () -> parent.stringField("name", Person::getName, child -> {
            callbacks.incrementAndGet();
            child.notNull();
            if (fatal) {
                throw error;
            }
            throw failure;
        }));

        assertSame(fatal ? error : failure, thrown);
        assertEquals(1, callbacks.get());
        assertSingleErrorAt(parent.build().validate(new Person()), "#", "existing");
    }

    @ParameterizedTest
    @ValueSource(strings = { "name", " given name ", "\u2003name\u3000", "postal name" })
    void givenANonblankStringFieldNameWhenTheSelectedValueIsNullThenPreservesTheExactPathSegment(String name) {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(name, Person::getName, child -> child.notNull("name.required", "Name required"))
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(new Person()), "#." + name, "name.required");

        assertAddedMetadata(error, "#." + name, "name.required", "Name required", Collections.emptyMap());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " \t", "Ada" })
    void givenANullEmptyWhitespaceOrPresentStringWhenUsingAnEmptyChildTemplateThenAddsNoImplicitConstraint(
            String value
    ) {
        Validator<Person> validator = Validator.builder(Person.class).stringField("name", Person::getName, child -> {
        }).build();

        assertTrue(validator.validate(personWithName(value)).isEmpty());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " \t", "Ada" })
    void givenStringRulesForTheSameFieldWhenBuildingRepeatedlyThenConfiguresOnceAndExtractsOncePerReachedValidation(
            String input
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        AtomicReference<String> observed = new AtomicReference<>();
        Validator<Object> shared = Validator.builder(Object.class).rule("included.invalid", value -> {
            evaluations.incrementAndGet();
            return false;
        }).build();
        Validator.Builder<Person> parent = Validator.builder(Person.class).stringField("name", person -> {
            extractions.incrementAndGet();
            return person.getName();
        }, child -> {
            configurations.incrementAndGet();
            child.notNull().rule("direct.invalid", "Direct", value -> {
                evaluations.incrementAndGet();
                observed.set(value);
                return false;
            }).include(shared).custom((value, errors) -> {
                evaluations.incrementAndGet();
                errors.add("custom.invalid");
            }).onlyIf(value -> {
                evaluations.incrementAndGet();
                return true;
            }, guarded -> guarded.rule("guarded.invalid", value -> {
                evaluations.incrementAndGet();
                return false;
            })).anyOf(options -> options.option(branch -> branch.rule(value -> {
                evaluations.incrementAndGet();
                return false;
            })).option(branch -> branch.rule(value -> {
                evaluations.incrementAndGet();
                return true;
            })));
        });
        Validator<Person> first = parent.build();
        Validator<Person> second = parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, extractions.get());
        assertEquals(0, evaluations.get());
        List<String> expected = new ArrayList<>(
                Arrays.asList(
                        "#.name [direct.invalid]",
                        "#.name [included.invalid]",
                        "#.name [custom.invalid]",
                        "#.name [guarded.invalid]"
                )
        );
        if (input == null) {
            expected.add("#.name [notNull]");
        }

        assertErrorsAt(first.validate(personWithName(input)), expected.toArray(new String[0]));
        assertSame(input, observed.get());
        assertEquals(1, extractions.get());
        assertEquals(7, evaluations.get());
        assertErrorsAt(second.validate(personWithName(input)), expected.toArray(new String[0]));
        assertEquals(2, extractions.get());
        assertEquals(14, evaluations.get());
        assertEquals(1, configurations.get());
        assertNoConfigurationState(first);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenANullParentWhenAStringFieldIsReachedThenReportsOneSkippedFieldWithoutExtractionOrChildExecution(
            boolean configured
    ) {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger children = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class).stringField("name", person -> {
            extractions.incrementAndGet();
            return person.getName();
        }, child -> {
            if (configured) {
                child.notNull().rule(value -> {
                    children.incrementAndGet();
                    return false;
                })
                        .custom((value, errors) -> {
                            children.incrementAndGet();
                            errors.add();
                        });
            }
        }).rule("outside.invalid", person -> false).build();

        assertErrorsAt(validator.validate(null), "#.name [validation.skipped]", "# [outside.invalid]");
        assertEquals(0, extractions.get());
        assertEquals(0, children.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("stringExtractorFailures")
    void givenAStringExtractorRuntimeFailureWhenValidatingThenReportsItOnceAtTheFieldAndContinuesIndependentRules(
            String description,
            RuntimeException failure,
            String message
    ) {
        AtomicInteger children = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class).stringField("name", person -> {
            throw failure;
        }, child -> child.rule(value -> {
            children.incrementAndGet();
            return false;
        }))
                .rule("outside.invalid", person -> false)
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(new Person()));

        assertErrorsAt(errors, "#.name [validation.executionFailed]", "# [outside.invalid]");
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, failure.getClass(), message);
        assertEmptyImmutableAttributes(execution);
        assertEquals(0, children.get(), description);
    }

    @ParameterizedTest
    @ValueSource(strings = { "extractor", "predicate", "custom" })
    void givenAJvmErrorInStringExtractionOrValidationWhenValidatingThenPropagatesTheSameError(String operation) {
        AssertionError failure = new AssertionError("Fatal String operation");
        Validator<Person> validator = Validator.builder(Person.class).stringField("name", person -> {
            if ("extractor".equals(operation)) {
                throw failure;
            }
            return person.getName();
        }, child -> {
            if ("predicate".equals(operation)) {
                child.rule(value -> {
                    throw failure;
                });
            } else if ("custom".equals(operation)) {
                child.custom((value, errors) -> {
                    throw failure;
                });
            }
        }).build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(new Person())));
    }

    @Test
    void givenAStringNodeWithGuardsAndOptionsWhenConfiguringThenCreatesFreshSameKindScopesWithIndependentStorage()
            throws ReflectiveOperationException {
        List<Validator.StringValidatorBuilder> scopes = new ArrayList<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .stringField("name", Person::getName, child -> {
                    scopes.add(child);
                    child.rule("parent.invalid", value -> false)
                            .onlyIf(value -> true, guarded -> {
                                scopes.add(guarded);
                                guarded.rule("guarded.invalid", value -> false);
                            })
                            .anyOf(options -> options.option(scopes::add).option(scopes::add));
                });
        assertEquals(4, scopes.size());
        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Validator.StringValidatorBuilder scope : scopes) {
            assertTrue(distinct.add(scope));
            assertSame(scopes.get(0).getClass(), scope.getClass());
        }
        assertSingleErrorAt(scopes.get(1).build().validate(null), "#", "guarded.invalid");
        assertTrue(scopes.get(2).build().validate(null).isEmpty());
        assertTrue(scopes.get(3).build().validate(null).isEmpty());
        Method factory = Validator.AbstractNodeBuilder.class.getDeclaredMethod("newScope");
        factory.setAccessible(true);
        Object created = factory.invoke(scopes.get(0));
        assertTrue(created instanceof Validator.StringValidatorBuilder);
        Validator.StringValidatorBuilder fresh = (Validator.StringValidatorBuilder) created;
        assertNotSame(scopes.get(0), fresh);
        assertSame(scopes.get(0).getClass(), fresh.getClass());
        assertTrue(fresh.build().validate(null).isEmpty());
        fresh.notNull("fresh.required");
        assertSingleErrorAt(fresh.build().validate(null), "#", "fresh.required");
        assertErrorsAt(parent.build().validate(new Person()), "#.name [parent.invalid]", "#.name [guarded.invalid]");
        assertEquals(4, scopes.size(), "Build and validate do not replay guarded/option configuration");
    }

    @Test
    void givenARetainedStringBuilderWhenItChangesBeforeAndAfterOuterBuildThenEachTemplateKeepsItsOwnSnapshot() {
        AtomicReference<Validator.StringValidatorBuilder> captured = new AtomicReference<>();
        AtomicInteger callbacks = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .stringField("name", Person::getName, child -> {
                    callbacks.incrementAndGet();
                    captured.set(child);
                });
        captured.get().rule("before", value -> false);
        Validator<Person> first = parent.build();
        captured.get().rule("after", value -> false);
        parent.rule("root.after", person -> false);
        Validator<Person> second = parent.build();
        captured.get().rule("unbuilt", value -> false);

        assertSingleErrorAt(first.validate(new Person()), "#.name", "before");
        assertErrorsAt(second.validate(new Person()), "#.name [before]", "#.name [after]", "# [root.after]");
        assertSingleErrorAt(first.validate(new Person()), "#.name", "before");
        assertEquals(1, callbacks.get());
        assertNoConfigurationState(first);
        assertNoConfigurationState(second);
    }

    @Test
    void givenNestedGuardedStringOptionsWhenRetainedRulesAndOptionsChangeThenSnapshotsTheTypedScopesAtEachOuterBuild() {
        AtomicReference<Validator.StringValidatorBuilder> leaf = new AtomicReference<>();
        AtomicReference<Validator.AnyOfOptions<String, Validator.StringValidatorBuilder>> choices = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        child -> child
                                .onlyIf(value -> true, guarded -> guarded.anyOf(options -> {
                                    choices.set(options);
                                    options.option(branch -> {
                                        leaf.set(branch);
                                        branch.rule("original", value -> false);
                                    });
                                }))
                );
        leaf.get().rule("before", value -> false);
        Validator<Person> first = parent.build();
        leaf.get().rule("after", value -> false);
        Validator<Person> second = parent.build();
        choices.get().option(branch -> {
        });
        Validator<Person> third = parent.build();

        ValidationError firstError = assertSingleErrorAt(first.validate(new Person()), "#.name", "anyOf.unsatisfied");
        ValidationError secondError = assertSingleErrorAt(second.validate(new Person()), "#.name", "anyOf.unsatisfied");
        assertErrorsAt(anyOfOptionErrors(firstError, 0), "#.name [original]", "#.name [before]");
        assertErrorsAt(anyOfOptionErrors(secondError, 0), "#.name [original]", "#.name [before]", "#.name [after]");
        assertTrue(third.validate(new Person()).isEmpty());
        assertSingleErrorAt(first.validate(new Person()), "#.name", "anyOf.unsatisfied");
        assertAnyOfDiagnosticsImmutable(firstError);
        assertAnyOfDiagnosticsImmutable(secondError);
    }

    @ParameterizedTest
    @ValueSource(strings = { "nullPerson", "nullAddress", "nullStreet", "presentStreet" })
    void givenAStringFieldUnderAnObjectFieldWhenValidatingThenComposesThePathAndBlocksOnlyTheUnavailableTraversal(
            String scenario
    ) {
        AtomicInteger extractions = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .stringField("streetName", value -> {
                                    extractions.incrementAndGet();
                                    return value.getStreetName();
                                }, street -> street.notNull("street.required"))
                )
                .build();
        Person input = "nullPerson".equals(scenario) ? null
                : new Person(
                        "nullAddress".equals(scenario) ? null
                                : new Address("nullStreet".equals(scenario) ? null : "Main Street")
                );

        List<ValidationError> errors = validator.validate(input);

        if ("nullPerson".equals(scenario)) {
            assertSingleErrorAt(errors, "#.address", "validation.skipped");
        } else if ("nullAddress".equals(scenario)) {
            assertSingleErrorAt(errors, "#.address.streetName", "validation.skipped");
        } else if ("nullStreet".equals(scenario)) {
            assertSingleErrorAt(errors, "#.address.streetName", "street.required");
        } else {
            assertTrue(errors.isEmpty());
        }
        assertEquals(scenario.endsWith("Street") ? 1 : 0, extractions.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenAStringFieldInsideAParentGuardWhenTheGuardIsEvaluatedThenExtractsOnlyWhenTheParentBlockIsActive(
            boolean active
    ) {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger callbacks = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(
                        person -> active,
                        guarded -> guarded
                                .stringField("name", person -> {
                                    extractions.incrementAndGet();
                                    return person.getName();
                                }, child -> {
                                    callbacks.incrementAndGet();
                                    child.notNull();
                                })
                )
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        if (active) {
            assertSingleErrorAt(errors, "#.name", "notNull");
        } else {
            assertTrue(errors.isEmpty());
        }
        assertEquals(active ? 1 : 0, extractions.get());
        assertEquals(1, callbacks.get());
    }

    @Test
    void givenAStringFieldInsideAParentAlternativeWhenItFailsThenReportsOneParentErrorWithTheFieldFailureInDiagnostics() {
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        options -> options
                                .option(
                                        branch -> branch.stringField(
                                                "name",
                                                Person::getName,
                                                name -> name.notNull("name.required")
                                        )
                                )
                )
                .build();

        ValidationError outer = assertSingleErrorAt(validator.validate(new Person()), "#", "anyOf.unsatisfied");

        assertSingleErrorAt(anyOfOptionErrors(outer, 0), "#.name", "name.required");
        assertAnyOfDiagnosticsImmutable(outer);
    }

    @Test
    void givenAStringPresenceCheckAndANullSuppressingGuardWhenValidatingThenKeepsPresenceAndIntentionalSkippingIndependent() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        name -> name
                                .notNull()
                                .onlyIf(
                                        Objects::nonNull,
                                        present -> present.rule("name.empty", value -> !value.isEmpty())
                                )
                )
                .build();

        assertSingleErrorAt(validator.validate(new Person()), "#.name", "notNull");
        assertSingleErrorAt(validator.validate(personWithName("")), "#.name", "name.empty");
        assertTrue(validator.validate(personWithName("Ada")).isEmpty());
    }

    @Test
    void givenTwoStringFieldsSelectingTheSameValueWhenOnlyOneBuilderChangesThenKeepsTheirRulesAndPathsIndependent() {
        AtomicReference<Validator.StringValidatorBuilder> first = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .stringField("firstName", Person::getName, first::set)
                .stringField("secondName", Person::getName, name -> name.notNull("second.required"));
        first.get().notNull("first.required");

        assertErrorsAt(
                parent.build().validate(new Person()),
                "#.firstName [first.required]",
                "#.secondName [second.required]"
        );
    }

    @Test
    void givenAStringValidatorBuiltFromACapturedChildWhenIncludedAtAnotherFieldThenRebasesItsRootExactlyOnce() {
        AtomicReference<Validator.StringValidatorBuilder> captured = new AtomicReference<>();
        Validator.builder(Person.class).stringField("original", Person::getName, captured::set);
        Validator<String> shared = captured.get().notNull("name.required").build();
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField("other", Person::getName, name -> name.include(shared))
                .build();

        assertSingleErrorAt(shared.validate(null), "#", "name.required");
        assertSingleErrorAt(validator.validate(new Person()), "#.other", "name.required");
    }

    @Test
    void givenAStringCustomCallbackWhenReportingOnANullValueThenDerivesDescendantTargetsAndExpiresEverySink() {
        AtomicReference<Validator.ErrorSink> captured = new AtomicReference<>();
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField("name", Person::getName, name -> name.custom((value, errors) -> {
                    assertNull(value);
                    captured.set(errors.field("detail").atIndex(2));
                    captured.get().add("detail.invalid", "Invalid", Collections.singletonMap("source", "String"));
                }))
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person()),
                "#.name.detail[2]",
                "detail.invalid"
        );

        assertAddedMetadata(
                error,
                "#.name.detail[2]",
                "detail.invalid",
                "Invalid",
                Collections.singletonMap("source", "String")
        );
        assertExpiredSinkOperations(captured.get());
    }

    @Test
    void givenAStringFieldTemplateWhenValidatingConcurrentlyThenKeepsExtractionResultsErrorsAndTypedScopesIsolated()
            throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(4);
        AtomicInteger callbacks = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class).rule(person -> {
            awaitConcurrentValidation(barrier);
            return true;
        }).stringField("name", person -> {
            extractions.incrementAndGet();
            return person.getName();
        }, name -> {
            callbacks.incrementAndGet();
            name.notNull()
                    .custom(
                            (value, errors) -> errors.field("length")
                                    .add(
                                            "length.invalid",
                                            "Length",
                                            Collections.singletonMap("length", value == null ? -1 : value.length())
                                    )
                    )
                    .onlyIf(
                            value -> value != null && value.isEmpty(),
                            empty -> empty.rule("empty.invalid", value -> false)
                    )
                    .anyOf(
                            options -> options.option(branch -> branch.rule(Objects::isNull))
                                    .option(branch -> branch.rule(value -> value != null && !value.isEmpty()))
                    );
        }).rule(person -> {
            awaitConcurrentValidation(barrier);
            return true;
        }).build();

        assertConcurrentResults(
                validator,
                Arrays.asList(null, new Person(), personWithName(""), personWithName("Ada")),
                new String[][] {
                        { "#.name [validation.skipped]" },
                        { "#.name [notNull]", "#.name.length [length.invalid]" },
                        { "#.name.length [length.invalid]", "#.name [empty.invalid]", "#.name [anyOf.unsatisfied]" },
                        { "#.name.length [length.invalid]" }
                },
                (person, errors) -> {
                    if (person != null) {
                        ValidationError length = errors.stream()
                                .filter(error -> "length.invalid".equals(error.getCode()))
                                .findFirst()
                                .get();
                        assertEquals(
                                Collections.singletonMap(
                                        "length",
                                        person.getName() == null ? -1 : person.getName().length()
                                ),
                                length.getAttributes()
                        );
                    }
                }
        );
        assertEquals(1, callbacks.get());
        assertEquals(3 * CONCURRENT_VALIDATIONS_PER_INPUT, extractions.get());
        assertNoConfigurationState(validator);
    }

    @Test
    void givenASelectedNullStringWhenPresenceAndNullSensitiveRulesRunThenCollectsPresenceExecutionAndIndependentFailures() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        name -> name
                                .notNull()
                                .rule("length.invalid", value -> value.length() > 0)
                                .rule("independent.invalid", value -> false)
                )
                .rule("outside.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(
                errors,
                "#.name [notNull]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]",
                "# [outside.invalid]"
        );
    }

    @Test
    void givenPublicStringSelectorContractsWhenCompilingThenPreservesParentAndStringSelfTypesWithPecsAndMethodReferences()
            throws IOException {
        String source = builderInterfaceClientSource(
                "static <T, B extends Validator.FieldSelection<T, B>> B select(Validator.FieldSelection<T, B> parent,\n"
                        + "    Function<? super T, ? extends String> extractor, Consumer<? super Validator.StringValidatorBuilder> rules) {\n"
                        + "  return parent.stringField(\"name\", extractor, rules);\n"
                        + "}\n"
                        + "static void configure() {\n"
                        + "  Consumer<Validator.StringValidatorBuilder> exact = child -> {\n"
                        + "    Validator.NodeBuilder<String, Validator.StringValidatorBuilder> node = child;\n"
                        + "    Validator.StringValidatorBuilder chained = child.notNull().notNull(\"required\").notNull(\"required\", \"Required\")\n"
                        + "        .rule(value -> true).rule(\"code\", value -> true).rule(\"code\", \"Message\", value -> true)\n"
                        + "        .include(Validator.builder(Object.class).build()).include(Validator.builder(CharSequence.class).build())\n"
                        + "        .custom((value, errors) -> { String text = value; errors.field(\"detail\").atIndex(0).add(); })\n"
                        + "        .onlyIf(value -> value != null, guarded -> { Validator.StringValidatorBuilder sameKind = guarded; })\n"
                        + "        .anyOf(options -> {\n"
                        + "          Validator.AnyOfOptions<String, Validator.StringValidatorBuilder> typed = options;\n"
                        + "          typed.option(branch -> { Validator.StringValidatorBuilder sameKind = branch; branch.rule(value -> value.length() > 0); });\n"
                        + "        }).anyOf(\"choice\", options -> options.option(Validator.StringValidatorBuilder::notNull))\n"
                        + "        .anyOf(\"choice\", \"Choose\", options -> options.option(branch -> branch.notNull()));\n"
                        + "    Consumer<Predicate<? super String>> register = child::rule;\n"
                        + "    register.accept(Objects::nonNull);\n"
                        + "    Validator<String> template = chained.build();\n"
                        + "  };\n"
                        + "  Function<Object, ? extends String> broadExtractor = Object::toString;\n"
                        + "  Consumer<Validator.NodeBuilder<String, Validator.StringValidatorBuilder>> broadRules = node -> node.notNull();\n"
                        + "  Validator.Builder<Person> parent = Validator.builder(Person.class);\n"
                        + "  Validator.FieldSelection<Person, Validator.Builder<Person>> selectors = parent;\n"
                        + "  Validator.Builder<Person> returned = select(selectors, broadExtractor, broadRules);\n"
                        + "  returned.stringField(\"name\", Person::getName, exact).rule(person -> person.getName() != null).build();\n"
                        + "  Consumer<Object> anyRules = ignored -> {};\n"
                        + "  parent.stringField(\"name\", Person::getName, anyRules);\n"
                        + "  Validator<String> genericRoot = Validator.builder(String.class)\n"
                        + "      .field(\"length\", String::length, length -> length.notNull())\n"
                        + "      .stringField(\"self\", Function.identity(), exact).build();\n"
                        + "}\n"
        );

        assertBuilderClientCompilation(source, true, "String selection retains the public parent and scalar contracts");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidStringSelectorClients")
    void givenAnInvalidStringSelectorClientWhenCompilingThenRejectsWrongExtractorsCallbacksAndCapabilityLeakage(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidStringSelectorClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "String selection rejects numeric extractors",
                "Validator.builder(Person.class).stringField(\"name\", person -> Integer.valueOf(1), child -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "String selection rejects an extractor declared to return CharSequence",
                "Function<Person, CharSequence> broad = Person::getName; Validator.builder(Person.class).stringField(\"name\", broad, child -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "String selection rejects an extractor requiring a narrower parent",
                "Function<Person, String> narrow = Person::getName; Validator.builder(Object.class).stringField(\"name\", narrow, child -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "String selection requires the String facade rather than the generic object facade",
                "Consumer<Validator.Builder<String>> wrong = child -> {}; Validator.builder(Person.class).stringField(\"name\", Person::getName, wrong);"
        );
        addInvalidBuilderClient(
                cases,
                "String rules reject an unrelated predicate input",
                "Predicate<Integer> wrong = value -> true; Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.rule(wrong));"
        );
        addInvalidBuilderClient(
                cases,
                "String inclusion rejects unrelated validators",
                "Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.include(Validator.builder(Integer.class).build()));"
        );
        addInvalidBuilderClient(
                cases,
                "String rule lambdas receive the child value rather than its parent",
                "Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.rule(value -> value.getName() != null));"
        );
        addInvalidBuilderClient(
                cases,
                "String facades do not expose generic field selectors",
                "Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.field(\"length\", String::length, length -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "String facades do not expose typed field selectors",
                "Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.stringField(\"self\", Function.identity(), inner -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "Common node contracts do not acquire String selectors",
                "Validator.NodeBuilder<Person, Validator.Builder<Person>> node = Validator.builder(Person.class); node.stringField(\"name\", Person::getName, child -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "Typed String options retain the String facade",
                "Consumer<Validator.Builder<String>> wrong = child -> {}; Validator.builder(Person.class).stringField(\"name\", Person::getName, child -> child.anyOf(options -> options.option(wrong)));"
        );
        addInvalidBuilderClient(
                cases,
                "The generic root factory does not automatically return a String facade",
                "Validator.StringValidatorBuilder wrong = Validator.builder(String.class);"
        );
        return cases.stream();
    }

    private static Stream<Arguments> stringExtractorFailures() {
        RuntimeException anonymous = new RuntimeException("Anonymous extraction failed") {
            private static final long serialVersionUID = 1L;
        };
        return Stream.of(
                Arguments.of("anonymous exception", anonymous, "Anonymous extraction failed"),
                Arguments.of("missing message", new IllegalStateException(), null),
                Arguments.of("throwing message accessor", new ThrowingMessageException(), null)
        );
    }

    private static Person personWithName(String name) {
        return new Person(name, null, 18, Collections.emptyList());
    }

    // P027-P029: shared text emptiness checks; null is an ordinary failure.

    @ParameterizedTest(name = "{0}")
    @MethodSource("notEmptyOverloads")
    void givenANotEmptyOverloadWhenInspectingItsContractThenBelongsToTheGenericTextCapabilityAndReturnsItsSelfType(
            String description,
            Class<?>[] parameters
    ) throws NoSuchMethodException {
        assertTrue(Validator.TextRules.class.isInterface());
        assertTrue(Modifier.isPublic(Validator.TextRules.class.getModifiers()));
        assertTrue(Validator.TextRules.class.isAssignableFrom(Validator.StringValidatorBuilder.class));
        assertEquals(CharSequence.class, Validator.TextRules.class.getTypeParameters()[0].getBounds()[0]);
        ParameterizedType bound = (ParameterizedType) Validator.TextRules.class.getTypeParameters()[1].getBounds()[0];
        assertSame(Validator.TextRules.class, bound.getRawType());
        assertArrayEquals(Validator.TextRules.class.getTypeParameters(), bound.getActualTypeArguments());
        Method method = Validator.StringValidatorBuilder.class.getMethod("notEmpty", parameters);
        assertSame(Validator.TextRules.class, method.getDeclaringClass(), description);
        assertEquals(Validator.TextRules.class.getTypeParameters()[1], method.getGenericReturnType(), description);
        assertTrue(Modifier.isPublic(method.getModifiers()), description);
        assertThrows(NoSuchMethodException.class, () -> Validator.NodeBuilder.class.getMethod("notEmpty", parameters));
        assertThrows(
                NoSuchMethodException.class,
                () -> Validator.AbstractNodeBuilder.class.getMethod("notEmpty", parameters)
        );
    }

    @ParameterizedTest(name = "overload={0}, input={1}, field={2}")
    @MethodSource("notEmptyInputs")
    void givenANullEmptyOrNonemptyStringWhenApplyingNotEmptyThenPreservesDefaultsOverridesPathsAndOrdinaryFailureSemantics(
            int overload,
            String input,
            boolean fieldScope
    ) {
        String customCode = " #.empty[7] ";
        String customMessage = "\t \n";
        Validator<String> validator = notEmptyTemplate(overload, customCode, customMessage);
        List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, input);

        if (input == null || input.isEmpty()) {
            String path = fieldScope ? "#.name" : "#";
            String code = overload == 0 ? "notEmpty" : customCode;
            ValidationError error = assertSingleErrorAt(errors, path, code);
            if (overload == 2) {
                assertEquals(customMessage, error.getMessage());
            } else {
                assertNonblankMessage(error);
                assertEquals(defaultNotEmptyMessage(), error.getMessage());
            }
            assertEmptyImmutableAttributes(error);
        } else {
            assertTrue(errors.isEmpty(), "Whitespace and every other nonempty String satisfy notEmpty");
        }
        assertThrows(UnsupportedOperationException.class, () -> errors.add(new ValidationError("#", "extra", "Extra")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidNotEmptyMetadata")
    void givenInvalidNotEmptyMetadataWhenConfiguringThenRejectsItWithoutDeferringFailureToValidation(
            String description,
            int overload,
            String code,
            String message
    ) {
        assertThrows(RuntimeException.class, () -> notEmptyTemplate(overload, code, message), description);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "\t\r\n", "\u2003" })
    void givenAnExplicitBlankNotEmptyMessageWhenValidationFailsThenPreservesItExactly(String message) {
        ValidationError error = assertSingleErrorAt(
                notEmptyTemplate(2, "empty.custom", message).validate(null),
                "#",
                "empty.custom"
        );

        assertEquals(message, error.getMessage());
        assertEmptyImmutableAttributes(error);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("notEmptyOverloads")
    void givenANotEmptyRuleOnAStringFacadeWhenRegisteringAndBuildingThenReturnsTheSameReceiverAndDoesNotRunOtherPredicates(
            String description,
            Class<?>[] parameters
    ) {
        Validator.StringValidatorBuilder child = capturedStringBuilder();
        AtomicInteger calls = new AtomicInteger();
        assertSame(child, registerNotEmpty(child, parameters.length, "empty.custom", "Empty"), description);
        child.rule("independent", value -> {
            calls.incrementAndGet();
            return true;
        });
        Validator<String> first = child.build();
        Validator<String> second = child.build();
        assertEquals(0, calls.get());

        assertEquals(1, first.validate(null).size());
        assertEquals(1, calls.get());
        assertEquals(1, second.validate(null).size());
        assertEquals(2, calls.get());
    }

    @Test
    void givenNullWithPresenceEmptinessAndNullSensitiveRulesWhenValidatingThenCollectsAllIndependentFailures() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        name -> name
                                .notNull()
                                .notEmpty()
                                .rule("length.invalid", value -> value.length() > 0)
                                .rule("independent.invalid", value -> false)
                )
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(
                errors,
                "#.name [notNull]",
                "#.name [notEmpty]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
    }

    @Test
    void givenANullParentWhenNotEmptyIsConfiguredOnItsStringFieldThenReportsOnlyTheBlockedTraversal() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField("name", Person::getName, name -> name.notNull().notEmpty())
                .build();

        assertSingleErrorAt(validator.validate(null), "#.name", "validation.skipped");
    }

    @Test
    void givenGuardedNotEmptyWhenTheStringIsAbsentThenAllowsAnIntentionalSilentSkip() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        name -> name.onlyIf(Objects::nonNull, present -> present.notEmpty("name.empty"))
                )
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
        assertSingleErrorAt(validator.validate(personWithName("")), "#.name", "name.empty");
        assertTrue(validator.validate(personWithName(" ")).isEmpty());
    }

    @Test
    void givenNotEmptyAsAnAlternativeWhenItFailsOrPassesThenPreservesTypedOptionsAndTheSingleOuterErrorContract() {
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField(
                        "name",
                        Person::getName,
                        name -> name.anyOf(
                                "name.choice",
                                "Choose",
                                options -> options.option(branch -> branch.notEmpty())
                                        .option(branch -> branch.rule("fallback.failed", value -> false))
                        )
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(new Person()), "#.name", "name.choice");
        assertSingleErrorAt(anyOfOptionErrors(error, 0), "#.name", "notEmpty");
        assertSingleErrorAt(anyOfOptionErrors(error, 1), "#.name", "fallback.failed");
        assertAnyOfDiagnosticsImmutable(error);
        assertTrue(validator.validate(personWithName(" ")).isEmpty());
    }

    @Test
    void givenNotEmptyAddedBetweenOuterBuildsWhenReusingTemplatesThenPreservesEarlierSnapshotsAndDuplicateDeclarations() {
        AtomicReference<Validator.StringValidatorBuilder> child = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .stringField("name", Person::getName, child::set);
        Validator<Person> empty = parent.build();
        child.get().notEmpty();
        Validator<Person> first = parent.build();
        child.get().notEmpty();
        Validator<Person> second = parent.build();

        assertTrue(empty.validate(new Person()).isEmpty());
        assertSingleErrorAt(first.validate(new Person()), "#.name", "notEmpty");
        assertErrorsAt(second.validate(new Person()), "#.name [notEmpty]", "#.name [notEmpty]");
        assertSingleErrorAt(first.validate(new Person()), "#.name", "notEmpty");
        assertNoConfigurationState(second);
    }

    @Test
    void givenAnIncludedNotEmptyTemplateWhenValidatingDifferentFieldsThenRebasesItsRootAndKeepsResultsIndependent() {
        Validator<String> shared = notEmptyTemplate(0, "unused", "Unused");
        Validator<Person> validator = Validator.builder(Person.class)
                .stringField("first", Person::getName, name -> name.include(shared))
                .stringField("second", Person::getName, name -> name.include(shared))
                .build();

        assertErrorsAt(validator.validate(new Person()), "#.first [notEmpty]", "#.second [notEmpty]");
        assertSingleErrorAt(shared.validate(null), "#", "notEmpty");
        assertTrue(validator.validate(personWithName(" ")).isEmpty());
    }

    @Test
    void givenANotEmptyTemplateWhenValidatingConcurrentlyThenKeepsPerCallResultsAndNullSemanticsIsolated()
            throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(4);
        Validator.StringValidatorBuilder child = capturedStringBuilder();
        child.rule(value -> {
            awaitConcurrentValidation(barrier);
            return true;
        })
                .notEmpty()
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                });

        assertConcurrentResults(
                child.build(),
                Arrays.asList(null, "", " ", "Ada"),
                new String[][] { { "# [notEmpty]" }, { "# [notEmpty]" }, {}, {} }
        );
    }

    @Test
    void givenTextCapabilityAndStringFacadeClientsWhenCompilingThenPreservesGenericCharSequenceAndSelfTypesWithoutSelectors()
            throws IOException {
        String source = builderInterfaceClientSource(
                "interface Text<C extends CharSequence> extends Validator.TextRules<C, Text<C>> { Text<C> marker(); }\n"
                        + "abstract static class Probe<C extends CharSequence> extends Validator.AbstractNodeBuilder<C, Text<C>> implements Text<C> {\n"
                        + "  final Text<C> configure() { return notEmpty().notEmpty(\"code\").notEmpty(\"code\", \"Message\").marker(); }\n"
                        + "}\n"
                        + "static void use() {\n"
                        + "  Validator.builder(Person.class).stringField(\"name\", Person::getName, name -> {\n"
                        + "    Validator.TextRules<String, Validator.StringValidatorBuilder> text = name;\n"
                        + "    Validator.StringValidatorBuilder same = text.notEmpty().notEmpty(\"code\").notEmpty(\"code\", \"Message\")\n"
                        + "        .notNull().rule(value -> value.length() > 0).onlyIf(value -> true, guarded -> guarded.notEmpty())\n"
                        + "        .anyOf(options -> options.option(Validator.StringValidatorBuilder::notEmpty));\n"
                        + "    Validator<String> template = same.build();\n"
                        + "  });\n"
                        + "}\n"
        ).replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        assertBuilderClientCompilation(source, true, "Text operations preserve C and the facade B");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidNotEmptyClients")
    void givenAnInvalidNotEmptyClientWhenCompilingThenRejectsCapabilityLeakageAndIncompatibleSelfTypes(
            String description,
            String source
    )
            throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> notEmptyOverloads() {
        return Stream.of(
                Arguments.of("notEmpty()", new Class<?>[0]),
                Arguments.of("notEmpty(code)", new Class<?>[] { String.class }),
                Arguments.of("notEmpty(code, message)", new Class<?>[] { String.class, String.class })
        );
    }

    private static Stream<Arguments> notEmptyInputs() {
        List<Arguments> cases = new ArrayList<>();
        for (int overload = 0; overload < 3; overload++) {
            for (String input : new String[] { null, "", " ", "\t\r\n", "\u2003", "\u0000", "Ada", "\uD83D\uDE42" }) {
                cases.add(Arguments.of(overload, input, false));
                cases.add(Arguments.of(overload, input, true));
            }
        }
        return cases.stream();
    }

    private static Stream<Arguments> invalidNotEmptyMetadata() {
        List<Arguments> cases = new ArrayList<>();
        for (int overload = 1; overload <= 2; overload++) {
            for (String code : new String[] { null, "", " ", "\t\r\n", "\u2003", "\u3000" }) {
                cases.add(Arguments.of("overload=" + overload + ", invalid code=" + code, overload, code, "Message"));
            }
        }
        cases.add(Arguments.of("null message", 2, "code", null));
        return cases.stream();
    }

    private static Stream<Arguments> invalidNotEmptyClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "Object roots do not have text constraints",
                "Validator.builder(String.class).notEmpty();"
        );
        addInvalidBuilderClient(
                cases,
                "Generic fields do not automatically become text facades",
                "Validator.builder(Person.class).field(\"name\", Person::getName, name -> name.notEmpty());"
        );
        addInvalidBuilderClient(
                cases,
                "notEmpty preserves the node-only String facade",
                "Validator.builder(Person.class).stringField(\"name\", Person::getName, name -> name.notEmpty().field(\"length\", String::length, child -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "Text capabilities reject non-CharSequence values",
                "Validator.TextRules<Integer, Validator.StringValidatorBuilder> wrong = null;"
        );
        addInvalidBuilderClient(
                cases,
                "Text capabilities bind the correct self type",
                "Validator.TextRules<String, Validator.Builder<String>> wrong = null;"
        );
        return cases.stream();
    }

    private static Validator.StringValidatorBuilder capturedStringBuilder() {
        AtomicReference<Validator.StringValidatorBuilder> captured = new AtomicReference<>();
        Validator.builder(Person.class).stringField("name", Person::getName, captured::set);
        return captured.get();
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B>> B registerNotEmpty(
            B text,
            int overload,
            String code,
            String message
    ) {
        if (overload == 0) {
            return text.notEmpty();
        }
        if (overload == 1) {
            return text.notEmpty(code);
        }
        if (overload == 2) {
            return text.notEmpty(code, message);
        }
        throw new AssertionError("Unknown notEmpty overload: " + overload);
    }

    private static Validator<String> notEmptyTemplate(int overload, String code, String message) {
        return registerNotEmpty(capturedStringBuilder(), overload, code, message).build();
    }

    private static String defaultNotEmptyMessage() {
        ValidationError error = assertSingleErrorAt(
                notEmptyTemplate(0, "unused", "Unused").validate(null),
                "#",
                "notEmpty"
        );
        assertNonblankMessage(error);
        return error.getMessage();
    }

    // P030-P041: shared blankness, UTF-16 length and whole-input regex rules.

    private enum TextConstraint {
        NOT_BLANK("notBlank"),
        MIN_LENGTH("minLength"),
        MAX_LENGTH("maxLength"),
        MATCHES("matches");

        private final String code;

        TextConstraint(String code) {
            this.code = code;
        }
    }

    @ParameterizedTest(name = "{0}, overload={1}, sequence={2}, field={3}, input={4}")
    @MethodSource("textConstraintInputs")
    void givenATextConstraintAndInputWhenValidatingThenPreservesItsOwnErrorsBoundariesMetadataAndCurrentPath(
            TextConstraint constraint,
            int overload,
            boolean sequence,
            boolean fieldScope,
            String input,
            boolean passes
    ) {
        if (sequence) {
            verifyTextConstraintInput(
                    capturedTextSequenceBuilder(),
                    StringBuilder::new,
                    constraint,
                    overload,
                    fieldScope,
                    input,
                    passes
            );
        } else {
            verifyTextConstraintInput(
                    capturedStringBuilder(),
                    Function.identity(),
                    constraint,
                    overload,
                    fieldScope,
                    input,
                    passes
            );
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyTextConstraintInput(
            B node,
            Function<String, C> convert,
            TextConstraint constraint,
            int overload,
            boolean fieldScope,
            String input,
            boolean passes
    ) {
        String code = " #.text.custom[7] ";
        String message = "\t \n";
        assertSame(node, registerTextConstraint(node, constraint, overload, 2, "[A-Z]{2}", code, message));
        Validator<C> validator = node.build();
        C value = input == null ? null : convert.apply(input);
        List<ValidationError> errors = textErrorsAt(validator, fieldScope, value);
        if (passes) {
            assertTrue(errors.isEmpty());
        } else {
            ValidationError error = assertSingleErrorAt(
                    errors,
                    fieldScope ? "#.text" : "#",
                    overload == 0 ? constraint.code : code
            );
            assertEquals(textConstraintAttributes(constraint, 2, "[A-Z]{2}"), error.getAttributes());
            assertImmutableAttributes(error);
            if (overload == 2) {
                assertEquals(message, error.getMessage());
            } else {
                assertNonblankMessage(error);
                ValidationError defaults = registerTextConstraint(
                        capturedStringBuilder(),
                        constraint,
                        0,
                        2,
                        "[A-Z]{2}",
                        "unused",
                        "Unused"
                ).build().validate(null).get(0);
                assertEquals(defaults.getMessage(), error.getMessage());
            }
        }
        assertThrows(
                UnsupportedOperationException.class,
                () -> errors.add(new ValidationError("#", "extra", "Extra"))
        );
        assertNoConfigurationState(validator);
    }

    private static Stream<Arguments> textConstraintInputs() {
        List<Arguments> cases = new ArrayList<>();
        addTextInputs(
                cases,
                TextConstraint.NOT_BLANK,
                new String[] { null, "", " ", "\t\r\n", "\u2003\u3000", " \t\u2003\n",
                        "A", " A ", "\u0000", "\u00a0", "\u2007", "\u202f", "\u200b", "\uD83D\uDE42" },
                new boolean[] { false, false, false, false, false, false,
                        true, true, true, true, true, true, true, true }
        );
        addTextInputs(
                cases,
                TextConstraint.MIN_LENGTH,
                new String[] { null, "", "A", "AB", "ABC", "  ", "\uD83D\uDE42", "e\u0301", "\uD83D" },
                new boolean[] { false, false, false, true, true, true, true, true, false }
        );
        addTextInputs(
                cases,
                TextConstraint.MAX_LENGTH,
                new String[] { null, "", "A", "AB", "ABC", "  ", "\uD83D\uDE42", "e\u0301", "\uD83D" },
                new boolean[] { false, true, true, true, false, true, true, true, true }
        );
        addTextInputs(
                cases,
                TextConstraint.MATCHES,
                new String[] { null, "", "A", "AB", "ABC", "xABy", " AB ", "AB\n" },
                new boolean[] { false, false, false, true, false, false, false, false }
        );
        return cases.stream();
    }

    private static void addTextInputs(
            List<Arguments> cases,
            TextConstraint constraint,
            String[] values,
            boolean[] passes
    ) {
        assertEquals(values.length, passes.length);
        for (int overload = 0; overload < 3; overload++) {
            for (boolean sequence : new boolean[] { false, true }) {
                for (boolean fieldScope : new boolean[] { false, true }) {
                    for (int i = 0; i < values.length; i++) {
                        cases.add(Arguments.of(constraint, overload, sequence, fieldScope, values[i], passes[i]));
                    }
                }
            }
        }
    }

    @ParameterizedTest(name = "{0}, overload={1}, sequence={2}, {3}")
    @MethodSource("invalidTextConstraintMetadata")
    void givenInvalidTextConstraintMetadataWhenConfiguringThenRejectsBeforeValidation(
            TextConstraint constraint,
            int overload,
            boolean sequence,
            String description,
            String code,
            String message
    ) {
        assertThrows(
                RuntimeException.class,
                () -> textConstraintTemplate(sequence, constraint, overload, 2, "[A-Z]{2}", code, message),
                description
        );
    }

    private static Stream<Arguments> invalidTextConstraintMetadata() {
        List<Arguments> cases = new ArrayList<>();
        String[] invalidCodes = { null, "", " ", "\t\r\n", "\u2003", "\u3000" };
        for (TextConstraint constraint : TextConstraint.values()) {
            for (boolean sequence : new boolean[] { false, true }) {
                for (int overload = 1; overload <= 2; overload++) {
                    for (int index = 0; index < invalidCodes.length; index++) {
                        cases.add(
                                Arguments.of(
                                        constraint,
                                        overload,
                                        sequence,
                                        "invalid code " + index,
                                        invalidCodes[index],
                                        "Message"
                                )
                        );
                    }
                }
                cases.add(Arguments.of(constraint, 2, sequence, "null message", "text.custom", null));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}, sequence={1}, message={2}")
    @MethodSource("blankTextConstraintMessages")
    void givenAnExplicitBlankTextConstraintMessageWhenItFailsThenPreservesItExactly(
            TextConstraint constraint,
            boolean sequence,
            String message
    ) {
        ValidationError error = assertSingleErrorAt(
                textConstraintTemplate(sequence, constraint, 2, 2, "[A-Z]{2}", "text.custom", message).validate(null),
                "#",
                "text.custom"
        );
        assertEquals(message, error.getMessage());
        assertEquals(textConstraintAttributes(constraint, 2, "[A-Z]{2}"), error.getAttributes());
    }

    private static Stream<Arguments> blankTextConstraintMessages() {
        return Stream.of(TextConstraint.values())
                .flatMap(
                        constraint -> Stream.of(false, true)
                                .flatMap(
                                        sequence -> Stream.of("", " ", "\t\r\n", "\u2003")
                                                .map(message -> Arguments.of(constraint, sequence, message))
                                )
                );
    }

    @ParameterizedTest(name = "{0}, overload={1}, sequence={2}, bound={3}")
    @MethodSource("invalidTextLengthBounds")
    void givenANegativeTextLengthBoundWhenConfiguringThenRejectsItWithoutRegisteringAPartialRule(
            TextConstraint constraint,
            int overload,
            boolean sequence,
            int bound
    ) {
        if (sequence) {
            assertRejectedTextLength(capturedTextSequenceBuilder(), constraint, overload, bound);
        } else {
            assertRejectedTextLength(capturedStringBuilder(), constraint, overload, bound);
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void assertRejectedTextLength(
            B node,
            TextConstraint constraint,
            int overload,
            int bound
    ) {
        assertThrows(
                RuntimeException.class,
                () -> registerTextConstraint(node, constraint, overload, bound, "unused", "length.custom", "Length")
                        .build()
        );
        assertTrue(node.build().validate(null).isEmpty());
        node.notNull();
        assertSingleErrorAt(node.build().validate(null), "#", "notNull");
    }

    private static Stream<Arguments> invalidTextLengthBounds() {
        return Stream.of(TextConstraint.MIN_LENGTH, TextConstraint.MAX_LENGTH)
                .flatMap(
                        constraint -> Stream.of(0, 1, 2)
                                .flatMap(
                                        overload -> Stream.of(false, true)
                                                .flatMap(
                                                        sequence -> Stream.of(-1, -10, Integer.MIN_VALUE)
                                                                .map(
                                                                        bound -> Arguments.of(
                                                                                constraint,
                                                                                overload,
                                                                                sequence,
                                                                                bound
                                                                        )
                                                                )
                                                )
                                )
                );
    }

    @ParameterizedTest(name = "{0}, overload={1}, sequence={2}, bound={3}")
    @MethodSource("edgeTextLengthBounds")
    void givenZeroOrMaximumIntegerTextLengthBoundsWhenValidatingThenUsesInclusiveLengthWithoutOverflow(
            TextConstraint constraint,
            int overload,
            boolean sequence,
            int bound
    ) {
        if (sequence) {
            verifyTextLengthEdges(capturedTextSequenceBuilder(), StringBuilder::new, constraint, overload, bound);
        } else {
            verifyTextLengthEdges(capturedStringBuilder(), Function.identity(), constraint, overload, bound);
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyTextLengthEdges(
            B node,
            Function<String, C> convert,
            TextConstraint constraint,
            int overload,
            int bound
    ) {
        Validator<C> template = registerTextConstraint(
                node,
                constraint,
                overload,
                bound,
                "unused",
                "length.custom",
                "Length"
        ).build();
        String code = overload == 0 ? constraint.code : "length.custom";
        ValidationError absent = assertSingleErrorAt(template.validate(null), "#", code);
        assertEquals(Collections.singletonMap(constraint.code, bound), absent.getAttributes());
        for (String text : Arrays.asList("", "A", "\uD83D\uDE42")) {
            boolean passes = constraint == TextConstraint.MIN_LENGTH
                    ? bound == 0
                    : bound == Integer.MAX_VALUE || text.isEmpty();
            List<ValidationError> errors = template.validate(convert.apply(text));
            if (passes) {
                assertTrue(errors.isEmpty());
            } else {
                assertSingleErrorAt(errors, "#", code);
            }
        }
    }

    private static Stream<Arguments> edgeTextLengthBounds() {
        return Stream.of(TextConstraint.MIN_LENGTH, TextConstraint.MAX_LENGTH)
                .flatMap(
                        constraint -> Stream.of(0, 1, 2)
                                .flatMap(
                                        overload -> Stream.of(false, true)
                                                .flatMap(
                                                        sequence -> Stream.of(0, Integer.MAX_VALUE)
                                                                .map(
                                                                        bound -> Arguments.of(
                                                                                constraint,
                                                                                overload,
                                                                                sequence,
                                                                                bound
                                                                        )
                                                                )
                                                )
                                )
                );
    }

    @ParameterizedTest(name = "regex={0}, value={1}, overload={3}, sequence={4}")
    @MethodSource("wholeTextRegexInputs")
    void givenRegexSyntaxFlagsAndEmptyInputsWhenMatchingThenMatchesTheWholeCurrentText(
            String regex,
            String input,
            boolean passes,
            int overload,
            boolean sequence
    ) {
        List<ValidationError> errors;
        if (sequence) {
            errors = registerTextConstraint(
                    capturedTextSequenceBuilder(),
                    TextConstraint.MATCHES,
                    overload,
                    0,
                    regex,
                    "regex.custom",
                    "Regex"
            ).build().validate(new StringBuilder(input));
        } else {
            errors = registerTextConstraint(
                    capturedStringBuilder(),
                    TextConstraint.MATCHES,
                    overload,
                    0,
                    regex,
                    "regex.custom",
                    "Regex"
            ).build().validate(input);
        }
        if (passes) {
            assertTrue(errors.isEmpty());
        } else {
            ValidationError error = assertSingleErrorAt(errors, "#", overload == 0 ? "matches" : "regex.custom");
            assertEquals(Collections.singletonMap("pattern", regex), error.getAttributes());
        }
    }

    private static Stream<Arguments> wholeTextRegexInputs() {
        List<Arguments> cases = new ArrayList<>();
        Object[][] inputs = {
                { "", "", true }, { "a*", "", true }, { "a+", "", false },
                { "AB", "AB", true }, { "AB", "xABy", false }, { "AB", "AB\n", false },
                { "(?i)ab", "Ab", true }, { "(?s)a.b", "a\nb", true }, { "a.b", "a\nb", false },
                { "a\\+b", "a+b", true }, { "a\\+b", "aaab", false }, { ".*", "", true }
        };
        for (Object[] input : inputs) {
            for (int overload = 0; overload < 3; overload++) {
                for (boolean sequence : new boolean[] { false, true }) {
                    cases.add(Arguments.of(input[0], input[1], input[2], overload, sequence));
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "regex={0}, overload={1}, sequence={2}")
    @MethodSource("invalidTextRegexes")
    void givenAnInvalidRegexWhenConfiguringThenRejectsItBeforeValidationEvenWithoutAnInput(
            String regex,
            int overload,
            boolean sequence
    ) {
        assertThrows(
                java.util.regex.PatternSyntaxException.class,
                () -> textConstraintTemplate(
                        sequence,
                        TextConstraint.MATCHES,
                        overload,
                        0,
                        regex,
                        "regex.custom",
                        "Regex"
                )
        );
    }

    private static Stream<Arguments> invalidTextRegexes() {
        return Stream.of("[", "(", "\\", "a{2,1}")
                .flatMap(
                        regex -> Stream.of(0, 1, 2)
                                .flatMap(
                                        overload -> Stream.of(false, true)
                                                .map(sequence -> Arguments.of(regex, overload, sequence))
                                )
                );
    }

    @ParameterizedTest(name = "overload={0}, sequence={1}")
    @MethodSource("textRegexOverloads")
    void givenANullRegexWhenConfiguringThenRejectsItWithoutDeferringFailureToValidation(
            int overload,
            boolean sequence
    ) {
        assertThrows(
                RuntimeException.class,
                () -> textConstraintTemplate(
                        sequence,
                        TextConstraint.MATCHES,
                        overload,
                        0,
                        null,
                        "regex.custom",
                        "Regex"
                )
        );
    }

    private static Stream<Arguments> textRegexOverloads() {
        return Stream.of(0, 1, 2)
                .flatMap(
                        overload -> Stream.of(false, true)
                                .map(sequence -> Arguments.of(overload, sequence))
                );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenAnInvalidRegexInsideAnInactiveGuardOrUnvisitedOptionWhenBuildingThenStillRejectsTheTemplate(
            int overload
    ) {
        assertThrows(
                java.util.regex.PatternSyntaxException.class,
                () -> capturedStringBuilder().onlyIf(
                        value -> false,
                        guarded -> registerTextConstraint(
                                guarded,
                                TextConstraint.MATCHES,
                                overload,
                                0,
                                "[",
                                "regex.custom",
                                "Regex"
                        )
                ).build()
        );
        assertThrows(
                java.util.regex.PatternSyntaxException.class,
                () -> capturedTextSequenceBuilder().anyOf(options -> options.option(branch -> {
                })
                        .option(
                                branch -> registerTextConstraint(
                                        branch,
                                        TextConstraint.MATCHES,
                                        overload,
                                        0,
                                        "[",
                                        "regex.custom",
                                        "Regex"
                                )
                        )
                ).build()
        );
    }

    @ParameterizedTest(name = "{0}, sequence={1}")
    @MethodSource("textConstraintKindsAndFacades")
    void givenTextConstraintsInGuardsAlternativesAndIncludesWhenValidatingThenPreservesTypedScopesAndComposition(
            TextConstraint constraint,
            boolean sequence
    ) {
        if (sequence) {
            verifyTextConstraintComposition(ValidatorTest::capturedTextSequenceBuilder, StringBuilder::new, constraint);
        } else {
            verifyTextConstraintComposition(ValidatorTest::capturedStringBuilder, Function.identity(), constraint);
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyTextConstraintComposition(
            Supplier<B> factory,
            Function<String, C> convert,
            TextConstraint constraint
    ) {
        Validator<C> shared = registerTextConstraint(factory.get(), constraint, 0, 2, "[A-Z]{2}", "unused", "Unused")
                .build();
        B guarded = factory.get();
        guarded.onlyIf(
                Objects::nonNull,
                scope -> registerTextConstraint(scope, constraint, 0, 2, "[A-Z]{2}", "unused", "Unused")
        );
        assertTrue(guarded.build().validate(null).isEmpty());
        assertSingleErrorAt(guarded.build().validate(convert.apply(invalidTextFor(constraint))), "#", constraint.code);
        B included = factory.get();
        assertSame(included, included.include(shared));
        assertSingleErrorAt(textErrorsAt(included.build(), true, null), "#.text", constraint.code);
        B choice = factory.get();
        choice.anyOf(
                options -> options.option(
                        scope -> registerTextConstraint(scope, constraint, 0, 2, "[A-Z]{2}", "unused", "Unused")
                )
                        .option(scope -> scope.rule("fallback.failed", value -> false))
        );
        ValidationError outer = assertSingleErrorAt(
                textErrorsAt(choice.build(), true, null),
                "#.text",
                "anyOf.unsatisfied"
        );
        ValidationError inner = assertSingleErrorAt(anyOfOptionErrors(outer, 0), "#.text", constraint.code);
        assertEquals(textConstraintAttributes(constraint, 2, "[A-Z]{2}"), inner.getAttributes());
        assertSingleErrorAt(anyOfOptionErrors(outer, 1), "#.text", "fallback.failed");
        assertAnyOfDiagnosticsImmutable(outer);
        assertTrue(choice.build().validate(convert.apply("AB")).isEmpty());
        assertNoConfigurationState(choice.build());
    }

    @ParameterizedTest(name = "{0}, sequence={1}")
    @MethodSource("textConstraintKindsAndFacades")
    void givenRetainedTypedTextScopesWhenConstraintsAreAddedAcrossBuildsThenSnapshotsEachDeclarationAndKeepsDuplicates(
            TextConstraint constraint,
            boolean sequence
    ) {
        if (sequence) {
            verifyTextConstraintSnapshots(capturedTextSequenceBuilder(), constraint);
        } else {
            verifyTextConstraintSnapshots(capturedStringBuilder(), constraint);
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyTextConstraintSnapshots(
            B node,
            TextConstraint constraint
    ) {
        AtomicReference<B> captured = new AtomicReference<>();
        node.onlyIf(value -> true, captured::set);
        Validator<C> empty = node.build();
        registerTextConstraint(captured.get(), constraint, 0, 2, "[A-Z]{2}", "unused", "Unused");
        Validator<C> first = node.build();
        registerTextConstraint(captured.get(), constraint, 0, 2, "[A-Z]{2}", "unused", "Unused");
        Validator<C> second = node.build();
        assertTrue(empty.validate(null).isEmpty());
        assertSingleErrorAt(first.validate(null), "#", constraint.code);
        assertErrorsAt(second.validate(null), "# [" + constraint.code + "]", "# [" + constraint.code + "]");
        assertSingleErrorAt(first.validate(null), "#", constraint.code);
        assertNoConfigurationState(second);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenAllTextConstraintsOnANullOrEmptyNodeWhenValidatingThenRetainsEveryIndependentFailureWithoutSkippedErrors(
            boolean sequence
    ) {
        if (sequence) {
            verifyCombinedTextConstraints(capturedTextSequenceBuilder(), StringBuilder::new);
        } else {
            verifyCombinedTextConstraints(capturedStringBuilder(), Function.identity());
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyCombinedTextConstraints(
            B node,
            Function<String, C> convert
    ) {
        node.notNull().notEmpty().notBlank().minLength(2).maxLength(2).matches("[A-Z]{2}");
        Validator<C> template = node.build();
        assertErrorsAt(
                template.validate(null),
                "# [notNull]",
                "# [notEmpty]",
                "# [notBlank]",
                "# [minLength]",
                "# [maxLength]",
                "# [matches]"
        );
        assertErrorsAt(
                template.validate(convert.apply("")),
                "# [notEmpty]",
                "# [notBlank]",
                "# [minLength]",
                "# [matches]"
        );
        Function<Object, C> missingText = value -> null;
        Validator<Object> parent = Validator.builder(Object.class)
                .field(
                        "text",
                        missingText,
                        child -> child.include(template)
                )
                .build();
        assertSingleErrorAt(parent.validate(null), "#.text", "validation.skipped");
        assertTrue(template.validate(convert.apply("AB")).isEmpty());
    }

    @ParameterizedTest(name = "{0}, jvmError={1}, field={2}")
    @MethodSource("throwingTextEvaluations")
    void givenATextValueWhoseOperationsThrowWhenEvaluatingThenCollectsRuntimeFailuresAndPropagatesJvmErrors(
            TextConstraint constraint,
            boolean jvmError,
            boolean fieldScope
    ) {
        AtomicReference<Validator.CharSequenceValidatorBuilder<ExplodingText>> captured = new AtomicReference<>();
        Validator.builder(ExplodingText.class).charSequenceField("text", Function.identity(), captured::set);
        registerTextConstraint(captured.get(), constraint, 0, 2, "[A-Z]{2}", "unused", "Unused");
        captured.get().rule("independent", value -> false);
        Validator<ExplodingText> template = captured.get().build();
        Throwable failure = jvmError ? new AssertionError("Text failed") : new IllegalStateException("Text failed");
        ExplodingText input = new ExplodingText(failure);
        if (jvmError) {
            assertSame(failure, assertThrows(AssertionError.class, () -> textErrorsAt(template, fieldScope, input)));
        } else {
            String path = fieldScope ? "#.text" : "#";
            List<ValidationError> errors = textErrorsAt(template, fieldScope, input);
            assertErrorsAt(errors, path + " [validation.executionFailed]", path + " [independent]");
            ValidationError error = errors.stream()
                    .filter(value -> "validation.executionFailed".equals(value.getCode()))
                    .findFirst()
                    .get();
            assertExceptionDetails(error, IllegalStateException.class, "Text failed");
        }
    }

    private static Stream<Arguments> throwingTextEvaluations() {
        return Stream.of(TextConstraint.values())
                .flatMap(
                        constraint -> Stream.of(false, true)
                                .flatMap(
                                        jvmError -> Stream.of(false, true)
                                                .map(field -> Arguments.of(constraint, jvmError, field))
                                )
                );
    }

    private static final class ExplodingText implements CharSequence {
        private final Throwable failure;

        private ExplodingText(Throwable failure) {
            this.failure = failure;
        }

        private RuntimeException fail() {
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            return (RuntimeException) failure;
        }

        @Override
        public int length() {
            throw fail();
        }

        @Override
        public char charAt(int index) {
            throw fail();
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw fail();
        }

        @Override
        public String toString() {
            throw fail();
        }
    }

    @ParameterizedTest(name = "{0}, buffer={1}")
    @MethodSource("textConstraintKindsAndFacades")
    void givenMutableCharSequenceContentWhenItChangesBetweenCallsThenValidatesTheCurrentContents(
            TextConstraint constraint,
            boolean buffer
    ) {
        if (buffer) {
            AtomicReference<Validator.CharSequenceValidatorBuilder<StringBuffer>> captured = new AtomicReference<>();
            Validator.builder(StringBuffer.class).charSequenceField("text", Function.identity(), captured::set);
            StringBuffer value = new StringBuffer("AB");
            Validator<StringBuffer> template = registerTextConstraint(
                    captured.get(),
                    constraint,
                    0,
                    2,
                    "[A-Z]{2}",
                    "unused",
                    "Unused"
            ).build();
            assertTrue(template.validate(value).isEmpty());
            value.replace(0, value.length(), invalidTextFor(constraint));
            assertSingleErrorAt(template.validate(value), "#", constraint.code);
            value.replace(0, value.length(), "AB");
            assertTrue(template.validate(value).isEmpty());
        } else {
            StringBuilder value = new StringBuilder("AB");
            Validator<StringBuilder> template = registerTextConstraint(
                    capturedTextSequenceBuilder(),
                    constraint,
                    0,
                    2,
                    "[A-Z]{2}",
                    "unused",
                    "Unused"
            ).build();
            assertTrue(template.validate(value).isEmpty());
            value.replace(0, value.length(), invalidTextFor(constraint));
            assertSingleErrorAt(template.validate(value), "#", constraint.code);
            value.replace(0, value.length(), "AB");
            assertTrue(template.validate(value).isEmpty());
        }
    }

    @ParameterizedTest(name = "{0}, sequence={1}")
    @MethodSource("textConstraintKindsAndFacades")
    void givenSharedTextConstraintsWhenValidatingConcurrentlyThenKeepsMatchingAndErrorStateLocalToEachCall(
            TextConstraint constraint,
            boolean sequence
    ) throws Exception {
        if (sequence) {
            verifyConcurrentTextConstraint(capturedTextSequenceBuilder(), StringBuilder::new, constraint);
        } else {
            verifyConcurrentTextConstraint(capturedStringBuilder(), Function.identity(), constraint);
        }
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> void verifyConcurrentTextConstraint(
            B node,
            Function<String, C> convert,
            TextConstraint constraint
    ) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(4);
        node.rule(value -> {
            awaitConcurrentValidation(barrier);
            return true;
        });
        registerTextConstraint(node, constraint, 0, 2, "[A-Z]{2}", "unused", "Unused");
        node.rule(value -> {
            awaitConcurrentValidation(barrier);
            return true;
        });
        assertConcurrentResults(
                node.build(),
                Arrays.asList(
                        null,
                        convert.apply(invalidTextFor(constraint)),
                        convert.apply("AB"),
                        convert.apply("CD")
                ),
                new String[][] {
                        { "# [" + constraint.code + "]" }, { "# [" + constraint.code + "]" }, {}, {}
                }
        );
    }

    @ParameterizedTest(name = "{0}, {1}, sequence={2}")
    @MethodSource("textConstraintContracts")
    void givenATextConstraintOverloadWhenInspectingItsContractThenBelongsToItsCapabilityAndPreservesItsSelfType(
            String method,
            Class<?>[] parameters,
            boolean sequence
    ) throws NoSuchMethodException {
        Class<?> owner = method.endsWith("Length") ? Validator.LengthRules.class : Validator.TextRules.class;
        Class<?> facade = sequence ? Validator.CharSequenceValidatorBuilder.class
                : Validator.StringValidatorBuilder.class;
        Method operation = facade.getMethod(method, parameters);
        assertSame(owner, operation.getDeclaringClass());
        assertTrue(Modifier.isPublic(owner.getModifiers()));
        assertTrue(owner.isInterface());
        assertEquals(owner.getTypeParameters()[1], operation.getGenericReturnType());
        assertThrows(NoSuchMethodException.class, () -> Validator.NodeBuilder.class.getMethod(method, parameters));
        assertThrows(NoSuchMethodException.class, () -> Validator.Builder.class.getMethod(method, parameters));
    }

    private static Stream<Arguments> textConstraintContracts() {
        List<Arguments> cases = new ArrayList<>();
        for (TextConstraint constraint : TextConstraint.values()) {
            for (int overload = 0; overload < 3; overload++) {
                List<Class<?>> parameters = new ArrayList<>();
                if (constraint == TextConstraint.MIN_LENGTH || constraint == TextConstraint.MAX_LENGTH) {
                    parameters.add(int.class);
                } else if (constraint == TextConstraint.MATCHES) {
                    parameters.add(String.class);
                }
                for (int index = 0; index < overload; index++) {
                    parameters.add(String.class);
                }
                cases.add(Arguments.of(constraint.code, parameters.toArray(new Class<?>[0]), false));
                cases.add(Arguments.of(constraint.code, parameters.toArray(new Class<?>[0]), true));
            }
        }
        return cases.stream();
    }

    @Test
    void givenSeparateTextAndLengthCapabilitiesWhenCompilingThenPreservesBothFacadesAndFreshScopeTypes()
            throws IOException {
        String source = builderInterfaceClientSource(
                "interface Text<C extends CharSequence> extends Validator.TextRules<C, Text<C>> { Text<C> marker(); }\n"
                        + "interface Length<C extends CharSequence> extends Validator.LengthRules<C, Length<C>> { Length<C> marker(); }\n"
                        + "abstract static class TextProbe<C extends CharSequence> extends Validator.AbstractNodeBuilder<C, Text<C>> implements Text<C> {\n"
                        + "  Text<C> configure() { return notBlank().matches(\".*\").notBlank(\"code\").matches(\".*\", \"code\").notBlank(\"code\", \"Message\").matches(\".*\", \"code\", \"Message\").marker(); }\n}\n"
                        + "abstract static class LengthProbe<C extends CharSequence> extends Validator.AbstractNodeBuilder<C, Length<C>> implements Length<C> {\n"
                        + "  Length<C> configure() { return minLength(0).maxLength(4).minLength(1, \"min\").maxLength(3, \"max\").minLength(1, \"min\", \"Minimum\").maxLength(3, \"max\", \"Maximum\").marker(); }\n}\n"
                        + "static void configure() {\n"
                        + "  Validator.builder(Person.class).stringField(\"name\", Person::getName, text -> {\n"
                        + "    Validator.LengthRules<String, Validator.StringValidatorBuilder> length = text;\n"
                        + "    Validator.StringValidatorBuilder same = length.minLength(1).notBlank().maxLength(8).matches(\".*\")\n"
                        + "        .onlyIf(Objects::nonNull, scope -> scope.notBlank().minLength(1).maxLength(8).matches(\".*\"))\n"
                        + "        .anyOf(options -> options.option(scope -> scope.notBlank().minLength(1).maxLength(8).matches(\".*\")));\n"
                        + "    Validator<String> built = same.build();\n  });\n"
                        + "  Validator.builder(StringBuilder.class).charSequenceField(\"text\", Function.identity(), text -> {\n"
                        + "    Validator.LengthRules<StringBuilder, Validator.CharSequenceValidatorBuilder<StringBuilder>> length = text;\n"
                        + "    Validator.CharSequenceValidatorBuilder<StringBuilder> same = length.minLength(1).notBlank().maxLength(8).matches(\".*\")\n"
                        + "        .rule(value -> value.capacity() >= 0).onlyIf(Objects::nonNull, scope -> scope.matches(\".*\").minLength(1))\n"
                        + "        .anyOf(options -> options.option(scope -> scope.notBlank().maxLength(8)));\n"
                        + "    Validator<StringBuilder> built = same.build();\n  });\n}\n"
        )
                .replace("package validatorclient;", "package org.zeplinko.commons.lang.ext.util.validation;");
        assertBuilderClientCompilation(source, true, "Text/Length capabilities and both facade self types compose");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTextConstraintClients")
    void givenAnInvalidTextConstraintClientWhenCompilingThenRejectsWrongBoundsCapabilitiesAndSelectorLeakage(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidTextConstraintClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "Long is not a text length bound",
                "Validator.builder(Person.class).stringField(\"text\", Person::getName, text -> text.minLength(1L));"
        );
        addInvalidBuilderClient(
                cases,
                "A numeric constraint is unavailable on a text facade",
                "Validator.builder(Person.class).stringField(\"text\", Person::getName, text -> text.notBlank().min(1));"
        );
        addInvalidBuilderClient(
                cases,
                "Text chaining does not expose field selection",
                "Validator.builder(Person.class).stringField(\"text\", Person::getName, text -> text.minLength(1).field(\"child\", Function.identity(), child -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "A generic object root has no text constraint",
                "Validator.builder(String.class).notBlank();"
        );
        addInvalidBuilderClient(
                cases,
                "Length capability requires a CharSequence node",
                "Validator.LengthRules<Integer, Validator.StringValidatorBuilder> invalid = null;"
        );
        addInvalidBuilderClient(
                cases,
                "Length capability must bind the matching facade self type",
                "Validator.LengthRules<String, Validator.BooleanValidatorBuilder> invalid = null;"
        );
        addInvalidBuilderClient(
                cases,
                "Regex input is a String expression",
                "Validator.builder(Person.class).stringField(\"text\", Person::getName, text -> text.matches(1));"
        );
        return cases.stream();
    }

    private static Stream<Arguments> textConstraintKindsAndFacades() {
        return Stream.of(TextConstraint.values())
                .flatMap(
                        constraint -> Stream.of(false, true)
                                .map(sequence -> Arguments.of(constraint, sequence))
                );
    }

    private static String invalidTextFor(TextConstraint constraint) {
        switch (constraint) {
            case NOT_BLANK:
                return " ";
            case MIN_LENGTH:
                return "A";
            case MAX_LENGTH:
                return "ABC";
            case MATCHES:
                return "A1";
            default:
                throw new AssertionError(constraint);
        }
    }

    private static Map<String, Object> textConstraintAttributes(TextConstraint constraint, int bound, String regex) {
        switch (constraint) {
            case NOT_BLANK:
                return Collections.emptyMap();
            case MIN_LENGTH:
            case MAX_LENGTH:
                return Collections.singletonMap(constraint.code, bound);
            case MATCHES:
                return Collections.singletonMap("pattern", regex);
            default:
                throw new AssertionError(constraint);
        }
    }

    private static Validator.CharSequenceValidatorBuilder<StringBuilder> capturedTextSequenceBuilder() {
        AtomicReference<Validator.CharSequenceValidatorBuilder<StringBuilder>> captured = new AtomicReference<>();
        Validator.builder(StringBuilder.class).charSequenceField("text", Function.identity(), captured::set);
        return captured.get();
    }

    private static <C> List<ValidationError> textErrorsAt(Validator<C> validator, boolean fieldScope, C value) {
        if (!fieldScope) {
            return validator.validate(value);
        }
        return Validator.builder(Object.class)
                .field("text", ignored -> value, child -> child.include(validator))
                .build()
                .validate(new Object());
    }

    private static Validator<?> textConstraintTemplate(
            boolean sequence,
            TextConstraint constraint,
            int overload,
            int bound,
            String regex,
            String code,
            String message
    ) {
        if (sequence) {
            return registerTextConstraint(
                    capturedTextSequenceBuilder(),
                    constraint,
                    overload,
                    bound,
                    regex,
                    code,
                    message
            ).build();
        }
        return registerTextConstraint(capturedStringBuilder(), constraint, overload, bound, regex, code, message)
                .build();
    }

    private static <C extends CharSequence, B extends Validator.TextRules<C, B> & Validator.LengthRules<C, B>> B registerTextConstraint(
            B node,
            TextConstraint constraint,
            int overload,
            int bound,
            String regex,
            String code,
            String message
    ) {
        switch (constraint) {
            case NOT_BLANK:
                return overload == 0 ? node.notBlank()
                        : overload == 1 ? node.notBlank(code) : node.notBlank(code, message);
            case MIN_LENGTH:
                return overload == 0 ? node.minLength(bound)
                        : overload == 1 ? node.minLength(bound, code) : node.minLength(bound, code, message);
            case MAX_LENGTH:
                return overload == 0 ? node.maxLength(bound)
                        : overload == 1 ? node.maxLength(bound, code) : node.maxLength(bound, code, message);
            case MATCHES:
                return overload == 0 ? node.matches(regex)
                        : overload == 1 ? node.matches(regex, code) : node.matches(regex, code, message);
            default:
                throw new AssertionError(constraint);
        }
    }

    // P043-P049: Boolean selection, typed scopes and null-rejecting truth
    // constraints.

    @Test
    void whenInspectingBooleanSelectionThenExposesAPecsFieldSelectorAndANodeOnlyBooleanCapability()
            throws NoSuchMethodException {
        Method method = Validator.Builder.class.getMethod("booleanField", String.class, Function.class, Consumer.class);
        assertSame(Validator.FieldSelection.class, method.getDeclaringClass());
        assertEquals(Validator.FieldSelection.class.getTypeParameters()[1], method.getGenericReturnType());
        assertLowerBound(
                method.getGenericParameterTypes()[1],
                0,
                Validator.FieldSelection.class.getTypeParameters()[0]
        );
        ParameterizedType extractor = (ParameterizedType) method.getGenericParameterTypes()[1];
        WildcardType result = assertInstanceOf(WildcardType.class, extractor.getActualTypeArguments()[1]);
        assertArrayEquals(new Type[] { Boolean.class }, result.getUpperBounds());
        assertLowerBound(method.getGenericParameterTypes()[2], 0, Validator.BooleanValidatorBuilder.class);
        assertTrue(Validator.BooleanValidatorBuilder.class.isInterface());
        assertTrue(Modifier.isPublic(Validator.BooleanValidatorBuilder.class.getModifiers()));
        assertTrue(Validator.BooleanRules.class.isAssignableFrom(Validator.BooleanValidatorBuilder.class));
        assertFalse(Validator.FieldSelection.class.isAssignableFrom(Validator.BooleanValidatorBuilder.class));
        assertFalse(Validator.BooleanValidatorBuilder.class.isInstance(Validator.builder(Boolean.class)));
        for (
            Class<?> type : Arrays.asList(
                    Validator.NodeBuilder.class,
                    Validator.AbstractNodeBuilder.class,
                    Validator.BooleanValidatorBuilder.class
            )
        ) {
            assertThrows(
                    NoSuchMethodException.class,
                    () -> type.getMethod("booleanField", String.class, Function.class, Consumer.class)
            );
        }
    }

    @ParameterizedTest(name = "{0}, arguments={1}")
    @MethodSource("booleanConstraintOverloads")
    void givenABooleanConstraintWhenInspectingItsSignatureThenBelongsToBooleanRulesAndRetainsItsSelfType(
            String operation,
            int overload
    )
            throws NoSuchMethodException {
        Class<?>[] parameters = booleanMetadataParameters(overload);
        Method method = Validator.BooleanValidatorBuilder.class.getMethod(operation, parameters);
        assertSame(Validator.BooleanRules.class, method.getDeclaringClass());
        assertEquals(Validator.BooleanRules.class.getTypeParameters()[0], method.getGenericReturnType());
        ParameterizedType bound = (ParameterizedType) Validator.BooleanRules.class.getTypeParameters()[0]
                .getBounds()[0];
        assertSame(Validator.BooleanRules.class, bound.getRawType());
        assertArrayEquals(Validator.BooleanRules.class.getTypeParameters(), bound.getActualTypeArguments());
        assertThrows(NoSuchMethodException.class, () -> Validator.NodeBuilder.class.getMethod(operation, parameters));
        assertThrows(
                NoSuchMethodException.class,
                () -> Validator.StringValidatorBuilder.class.getMethod(operation, parameters)
        );
    }

    @ParameterizedTest(name = "{0}, overload={1}, value={2}, field={3}")
    @MethodSource("booleanConstraintCases")
    void givenATrueFalseOrNullBooleanWhenApplyingATruthConstraintThenUsesItsOwnMetadataForUnsatisfiedValuesAtTheCurrentPath(
            String operation,
            int overload,
            Boolean value,
            boolean fieldScope
    ) {
        String code = " #.truth[7] ";
        String message = "\t \n";
        Validator<Boolean> validator = booleanTemplate(operation, overload, code, message);
        List<ValidationError> errors = validateBooleanAtScope(validator, fieldScope, value);
        boolean expected = "isTrue".equals(operation);
        String path = fieldScope ? "#.enabled" : "#";
        if (value != null && value.booleanValue() == expected) {
            assertTrue(errors.isEmpty());
        } else {
            String expectedCode = overload == 0 ? operation : code;
            ValidationError error = assertSingleErrorAt(errors, path, expectedCode);
            if (overload == 2) {
                assertEquals(message, error.getMessage());
            } else {
                assertNonblankMessage(error);
                assertEquals(defaultBooleanMessage(operation), error.getMessage());
            }
            assertEmptyImmutableAttributes(error);
        }
        assertThrows(UnsupportedOperationException.class, () -> errors.add(new ValidationError("#", "extra", "Extra")));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenAPrimitiveBooleanGetterWhenSelectingItThenBoxesTheValueAndRetainsTheParentBuilder(boolean value) {
        AtomicReference<Boolean> observed = new AtomicReference<>();
        AtomicReference<Validator.BooleanValidatorBuilder> child = new AtomicReference<>();
        Validator.Builder<BooleanInput> parent = Validator.builder(BooleanInput.class);
        assertSame(parent, parent.booleanField("enabled", BooleanInput::isPrimitive, flag -> {
            child.set(flag);
            flag.rule(actual -> {
                observed.set(actual);
                return true;
            });
        }));

        assertTrue(parent.build().validate(new BooleanInput(value)).isEmpty());
        assertEquals(Boolean.valueOf(value), observed.get());
        assertTrue(Modifier.isPrivate(child.get().getClass().getModifiers()));
        assertTrue(Modifier.isFinal(child.get().getClass().getModifiers()));
        assertTrue(Validator.AbstractNodeBuilder.class.isAssignableFrom(child.get().getClass()));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "\u2003", "a.b", "a[0]", "a]", "#" })
    void givenAnInvalidBooleanFieldNameWhenRegisteringThenRejectsBeforeConfiguringTheChild(String name) {
        AtomicInteger callbacks = new AtomicInteger();
        Validator.Builder<BooleanInput> parent = Validator.builder(BooleanInput.class);
        assertThrows(
                RuntimeException.class,
                () -> parent.booleanField(name, BooleanInput::getBoxed, child -> callbacks.incrementAndGet())
        );
        assertEquals(0, callbacks.get());
        assertTrue(parent.build().validate(null).isEmpty());
    }

    @Test
    void givenNullBooleanSelectorFunctionsWhenRegisteringThenRejectsWithoutExecutingOtherCallbacks() {
        AtomicInteger callbacks = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        Validator.Builder<BooleanInput> parent = Validator.builder(BooleanInput.class);
        assertThrows(
                RuntimeException.class,
                () -> parent.booleanField("enabled", null, flag -> callbacks.incrementAndGet())
        );
        assertThrows(RuntimeException.class, () -> parent.booleanField("enabled", input -> {
            extractions.incrementAndGet();
            return input.getBoxed();
        }, null));
        assertEquals(0, callbacks.get());
        assertEquals(0, extractions.get());
    }

    @ParameterizedTest
    @ValueSource(strings = { "runtime", "jvm" })
    void givenAThrowingBooleanConfigurationCallbackWhenRegisteringThenPropagatesTheSameFailureWithoutAttachingACondition(
            String outcome
    ) {
        RuntimeException failure = new IllegalStateException("Boolean configuration");
        AssertionError fatal = new AssertionError("Fatal Boolean configuration");
        Validator.Builder<BooleanInput> parent = Validator.builder(BooleanInput.class);
        Throwable thrown = assertThrows(
                Throwable.class,
                () -> parent.booleanField("enabled", BooleanInput::getBoxed, flag -> {
                    flag.notNull();
                    if ("jvm".equals(outcome)) {
                        throw fatal;
                    }
                    throw failure;
                })
        );
        assertSame("jvm".equals(outcome) ? fatal : failure, thrown);
        assertTrue(parent.build().validate(new BooleanInput(null)).isEmpty());
    }

    @Test
    void givenAnEmptyBooleanFieldTemplateWhenSelectingNullThenAddsNoImplicitPresenceOrTruthConstraint() {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField("enabled", BooleanInput::getBoxed, flag -> {
                })
                .build();
        assertTrue(validator.validate(new BooleanInput(null)).isEmpty());
        assertSingleErrorAt(validator.validate(null), "#.enabled", "validation.skipped");
    }

    @Test
    void givenANullBooleanWithPresenceTruthAndIndependentRulesWhenValidatingThenCollectsEachConstraintAndIndependentFailure() {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.notNull().isTrue().isFalse().rule("independent", value -> false)
                )
                .build();
        assertErrorsAt(
                validator.validate(new BooleanInput(null)),
                "#.enabled [notNull]",
                "#.enabled [isTrue]",
                "#.enabled [isFalse]",
                "#.enabled [independent]"
        );
        assertSingleErrorAt(validator.validate(null), "#.enabled", "validation.skipped");
    }

    @Test
    void givenBooleanRulesInsideANullSuppressingGuardWhenValueIsNullThenIntentionallySkipsThoseChecks() {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.onlyIf(Objects::nonNull, present -> present.isTrue())
                )
                .build();
        assertTrue(validator.validate(new BooleanInput(null)).isEmpty());
        assertSingleErrorAt(validator.validate(new BooleanInput(false)), "#.enabled", "isTrue");
        assertTrue(validator.validate(new BooleanInput(true)).isEmpty());
    }

    @Test
    void givenBooleanRulesWhenBuildingAndValidatingRepeatedlyThenConfiguresOnceAndExtractsOncePerReachedValidation() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger callbacks = new AtomicInteger();
        List<Validator.BooleanValidatorBuilder> scopes = new ArrayList<>();
        Validator.Builder<BooleanInput> parent = Validator.builder(BooleanInput.class)
                .booleanField("enabled", value -> {
                    extractions.incrementAndGet();
                    return value.getBoxed();
                }, flag -> {
                    configurations.incrementAndGet();
                    scopes.add(flag);
                    flag.notNull()
                            .isTrue()
                            .custom((value, errors) -> callbacks.incrementAndGet())
                            .onlyIf(value -> true, guarded -> {
                                scopes.add(guarded);
                                guarded.isTrue();
                            })
                            .anyOf(options -> options.option(branch -> {
                                scopes.add(branch);
                                branch.isTrue();
                            })
                                    .option(branch -> {
                                        scopes.add(branch);
                                        branch.isFalse();
                                    })
                            );
                });
        Validator<BooleanInput> first = parent.build();
        Validator<BooleanInput> second = parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, extractions.get());
        assertEquals(0, callbacks.get());
        assertEquals(4, scopes.size());
        Set<Object> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Validator.BooleanValidatorBuilder scope : scopes) {
            assertTrue(distinct.add(scope));
            assertSame(scopes.get(0).getClass(), scope.getClass());
        }
        assertTrue(first.validate(new BooleanInput(true)).isEmpty());
        assertErrorsAt(second.validate(new BooleanInput(false)), "#.enabled [isTrue]", "#.enabled [isTrue]");
        assertEquals(2, extractions.get());
        assertEquals(2, callbacks.get());
        assertEquals(1, configurations.get());
        assertNoConfigurationState(first);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBooleanMetadata")
    void givenInvalidBooleanConstraintMetadataWhenConfiguringThenRejectsItBeforeValidation(
            String description,
            String operation,
            int overload,
            String code,
            String message
    ) {
        assertThrows(RuntimeException.class, () -> booleanTemplate(operation, overload, code, message), description);
    }

    @ParameterizedTest(name = "{0}, {1}")
    @MethodSource("booleanConstraintOverloads")
    void givenRepeatedBooleanConstraintDeclarationsWhenBuildingAcrossEditsThenPreservesDuplicatesAndEarlierSnapshots(
            String operation,
            int overload
    ) {
        Validator.BooleanValidatorBuilder flag = capturedBooleanBuilder();
        assertSame(flag, registerBooleanConstraint(flag, operation, overload, "truth.custom", "Truth"));
        Validator<Boolean> first = flag.build();
        registerBooleanConstraint(flag, operation, overload, "truth.custom", "Truth");
        Validator<Boolean> second = flag.build();
        Boolean failing = Boolean.valueOf(!"isTrue".equals(operation));
        String code = overload == 0 ? operation : "truth.custom";
        assertSingleErrorAt(first.validate(failing), "#", code);
        assertErrorsAt(second.validate(failing), "# [" + code + "]", "# [" + code + "]");
        assertSingleErrorAt(first.validate(failing), "#", code);
    }

    @Test
    void givenBooleanAlternativesWhenTheSelectedValueIsNullThenReportsOneOuterErrorAndPreservesConstraintDiagnostics() {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.anyOf(
                                "truth.choice",
                                "Choose",
                                options -> options.option(branch -> branch.isTrue())
                                        .option(branch -> branch.isFalse())
                        )
                )
                .build();
        ValidationError error = assertSingleErrorAt(
                validator.validate(new BooleanInput(null)),
                "#.enabled",
                "truth.choice"
        );
        assertSingleErrorAt(anyOfOptionErrors(error, 0), "#.enabled", "isTrue");
        assertSingleErrorAt(anyOfOptionErrors(error, 1), "#.enabled", "isFalse");
        assertAnyOfDiagnosticsImmutable(error);
        assertTrue(validator.validate(new BooleanInput(true)).isEmpty());
        assertTrue(validator.validate(new BooleanInput(false)).isEmpty());
    }

    @Test
    void givenBooleanValidationUnderAnObjectFieldWhenReachedThenComposesItsPathWithoutUnboxingNull() {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .field(
                        "copy",
                        Function.identity(),
                        copy -> copy
                                .booleanField("enabled", BooleanInput::getBoxed, flag -> flag.isTrue())
                )
                .build();
        assertSingleErrorAt(validator.validate(new BooleanInput(null)), "#.copy.enabled", "isTrue");
        assertSingleErrorAt(validator.validate(new BooleanInput(false)), "#.copy.enabled", "isTrue");
        assertSingleErrorAt(validator.validate(null), "#.copy", "validation.skipped");
    }

    @Test
    void givenBooleanExtractionOrChildExecutionFailuresWhenValidatingThenPreservesExecutionErrorsAndIndependentRules() {
        Validator<BooleanInput> extractor = Validator.builder(BooleanInput.class).booleanField("enabled", value -> {
            throw new IllegalStateException("Boolean extractor");
        }, flag -> flag.isTrue()).rule("outside", value -> false).build();
        assertErrorsAt(
                extractor.validate(new BooleanInput(true)),
                "#.enabled [validation.executionFailed]",
                "# [outside]"
        );
        Validator<BooleanInput> child = Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.isTrue()
                                .rule("unbox", value -> value.booleanValue())
                                .rule("independent", value -> false)
                )
                .build();
        assertErrorsAt(
                child.validate(new BooleanInput(null)),
                "#.enabled [isTrue]",
                "#.enabled [validation.executionFailed]",
                "#.enabled [independent]"
        );
    }

    @Test
    void givenAReusableBooleanTemplateWhenIncludedInAnotherFieldThenRebasesItsRootAndRejectsNullWithItsConstraintCode() {
        Validator<Boolean> shared = booleanTemplate("isTrue", 0, "unused", "Unused");
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField("enabled", BooleanInput::getBoxed, flag -> flag.include(shared))
                .build();
        assertSingleErrorAt(shared.validate(false), "#", "isTrue");
        assertSingleErrorAt(validator.validate(new BooleanInput(false)), "#.enabled", "isTrue");
        assertSingleErrorAt(validator.validate(new BooleanInput(null)), "#.enabled", "isTrue");
    }

    @Test
    void givenAComposedBooleanTemplateWhenValidatingConcurrentlyThenKeepsNullableBoxedResultsAndErrorListsIsolated()
            throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(4);
        Validator.BooleanValidatorBuilder flag = capturedBooleanBuilder();
        flag.rule(value -> {
            awaitConcurrentValidation(barrier);
            return true;
        })
                .notNull()
                .isTrue()
                .isFalse()
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                });
        assertConcurrentResults(
                flag.build(),
                Arrays.asList(null, true, false, true),
                new String[][] {
                        { "# [notNull]", "# [isTrue]", "# [isFalse]" },
                        { "# [isFalse]" }, { "# [isTrue]" }, { "# [isFalse]" }
                }
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenADistinctBooleanWrapperWhenValidatingThenUsesItsValueRatherThanObjectIdentity(boolean value) {
        Boolean distinct = new Boolean(value);
        assertTrue(booleanTemplate(value ? "isTrue" : "isFalse", 0, "unused", "Unused").validate(distinct).isEmpty());
    }

    @Test
    void givenBooleanPublicContractsWhenCompilingThenSupportsPrimitiveBoxedAndSupertypeExtractorsAndPreservesTypedChaining()
            throws IOException {
        String source = builderInterfaceClientSource(
                "static class Flag { Boolean getBoxed() { return null; } boolean isPrimitive() { return true; } }\n"
                        + "static void configure() {\n"
                        + "  Consumer<Validator.BooleanValidatorBuilder> rules = flag -> {\n"
                        + "    Validator.BooleanRules<Validator.BooleanValidatorBuilder> capability = flag;\n"
                        + "    Validator.BooleanValidatorBuilder same = capability.isTrue().isTrue(\"code\").isTrue(\"code\", \"Message\")\n"
                        + "        .isFalse().isFalse(\"code\").isFalse(\"code\", \"Message\").notNull()\n"
                        + "        .rule(value -> value.booleanValue()).include(Validator.builder(Object.class).build())\n"
                        + "        .custom((value, errors) -> { Boolean typed = value; errors.add(); })\n"
                        + "        .onlyIf(value -> value != null, guarded -> guarded.isTrue())\n"
                        + "        .anyOf(options -> {\n"
                        + "          Validator.AnyOfOptions<Boolean, Validator.BooleanValidatorBuilder> typed = options;\n"
                        + "          typed.option(Validator.BooleanValidatorBuilder::isTrue).option(branch -> branch.isFalse());\n"
                        + "        });\n"
                        + "    Validator<Boolean> template = same.build();\n"
                        + "  };\n"
                        + "  Validator.Builder<Flag> parent = Validator.builder(Flag.class);\n"
                        + "  Validator.Builder<Flag> returned = parent.booleanField(\"primitive\", Flag::isPrimitive, rules)\n"
                        + "      .booleanField(\"boxed\", Flag::getBoxed, rules);\n"
                        + "  Function<Object, ? extends Boolean> wide = ignored -> Boolean.TRUE;\n"
                        + "  Consumer<Validator.NodeBuilder<Boolean, Validator.BooleanValidatorBuilder>> broad = node -> node.notNull();\n"
                        + "  returned.booleanField(\"wide\", wide, broad).build();\n"
                        + "}\n"
        );
        assertBuilderClientCompilation(
                source,
                true,
                "Boolean producers, consumers and self types compose without casts"
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBooleanClients")
    void givenAnInvalidBooleanClientWhenCompilingThenRejectsWrongValuesFacadesAndCapabilityLeakage(
            String description,
            String source
    )
            throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidBooleanClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "Boolean selection rejects String extractors",
                "Validator.builder(Person.class).booleanField(\"enabled\", Person::getName, flag -> {});"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean selection rejects generic-object callbacks",
                "Consumer<Validator.Builder<Boolean>> wrong = flag -> {}; Validator.builder(Object.class).booleanField(\"enabled\", value -> true, wrong);"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean selection rejects String-facade callbacks",
                "Consumer<Validator.StringValidatorBuilder> wrong = flag -> {}; Validator.builder(Object.class).booleanField(\"enabled\", value -> true, wrong);"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean predicates retain the Boolean input type",
                "Predicate<String> wrong = value -> true; Validator.builder(Object.class).booleanField(\"enabled\", value -> true, flag -> flag.rule(wrong));"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean facades remain node-only",
                "Validator.builder(Object.class).booleanField(\"enabled\", value -> true, flag -> flag.isTrue().field(\"child\", Function.identity(), child -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "Generic Boolean roots do not acquire specialized truth rules",
                "Validator.builder(Boolean.class).isTrue();"
        );
        addInvalidBuilderClient(
                cases,
                "Generic Boolean fields do not acquire specialized truth rules",
                "Validator.builder(Object.class).field(\"enabled\", value -> true, flag -> flag.isFalse());"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean rule self types cannot use another scalar facade",
                "Validator.BooleanRules<Validator.StringValidatorBuilder> wrong = null;"
        );
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("booleanConstraintOverloads")
    void givenAnExplicitNonNullGuardWhenApplyingATruthConstraintThenAllowsNullAndTheMatchingValueOnly(
            String operation,
            int overload
    ) {
        Validator<BooleanInput> validator = Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.onlyIf(
                                Objects::nonNull,
                                present -> registerBooleanConstraint(
                                        present,
                                        operation,
                                        overload,
                                        "optional.truth",
                                        "Optional truth"
                                )
                        )
                )
                .build();
        Boolean matching = Boolean.valueOf("isTrue".equals(operation));
        assertTrue(validator.validate(new BooleanInput(null)).isEmpty());
        assertTrue(validator.validate(new BooleanInput(matching)).isEmpty());
        ValidationError error = assertSingleErrorAt(
                validator.validate(new BooleanInput(!matching.booleanValue())),
                "#.enabled",
                overload == 0 ? operation : "optional.truth"
        );
        assertEmptyImmutableAttributes(error);
    }

    @Test
    void givenANullOrTruePredicateWhenValidatingThenAllowsNullAndTrueAndRejectsFalseWithTheCallerCode() {
        Validator<Boolean> validator = capturedBooleanBuilder()
                .rule("nullable.truth", "Must be null or true", value -> value == null || Boolean.TRUE.equals(value))
                .build();
        assertTrue(validator.validate(null).isEmpty());
        assertTrue(validator.validate(true).isEmpty());
        assertSingleErrorAt(validator.validate(false), "#", "nullable.truth");
    }

    private static Stream<Arguments> booleanConstraintOverloads() {
        return Stream.of("isTrue", "isFalse")
                .flatMap(
                        operation -> Stream.of(
                                Arguments.of(operation, 0),
                                Arguments.of(operation, 1),
                                Arguments.of(operation, 2)
                        )
                );
    }

    private static Stream<Arguments> booleanConstraintCases() {
        List<Arguments> cases = new ArrayList<>();
        for (String operation : Arrays.asList("isTrue", "isFalse")) {
            for (int overload = 0; overload < 3; overload++) {
                for (Boolean value : new Boolean[] { null, true, false }) {
                    cases.add(Arguments.of(operation, overload, value, false));
                    cases.add(Arguments.of(operation, overload, value, true));
                }
            }
        }
        return cases.stream();
    }

    private static Stream<Arguments> invalidBooleanMetadata() {
        List<Arguments> cases = new ArrayList<>();
        for (String operation : Arrays.asList("isTrue", "isFalse")) {
            for (int overload = 1; overload <= 2; overload++) {
                for (String code : new String[] { null, "", " ", "\t\r\n", "\u2003", "\u3000" }) {
                    cases.add(
                            Arguments.of(
                                    operation + " overload=" + overload + " invalid code=" + code,
                                    operation,
                                    overload,
                                    code,
                                    "Message"
                            )
                    );
                }
            }
            cases.add(Arguments.of(operation + " null message", operation, 2, "code", null));
        }
        return cases.stream();
    }

    private static Class<?>[] booleanMetadataParameters(int overload) {
        if (overload == 0) {
            return new Class<?>[0];
        }
        if (overload == 1) {
            return new Class<?>[] { String.class };
        }
        if (overload == 2) {
            return new Class<?>[] { String.class, String.class };
        }
        throw new AssertionError(overload);
    }

    private static Validator.BooleanValidatorBuilder capturedBooleanBuilder() {
        AtomicReference<Validator.BooleanValidatorBuilder> captured = new AtomicReference<>();
        Validator.builder(BooleanInput.class).booleanField("enabled", BooleanInput::getBoxed, captured::set);
        return captured.get();
    }

    private static <B extends Validator.BooleanRules<B>> B registerBooleanConstraint(
            B flag,
            String operation,
            int overload,
            String code,
            String message
    ) {
        if ("isTrue".equals(operation)) {
            if (overload == 0) {
                return flag.isTrue();
            }
            if (overload == 1) {
                return flag.isTrue(code);
            }
            if (overload == 2) {
                return flag.isTrue(code, message);
            }
        } else if ("isFalse".equals(operation)) {
            if (overload == 0) {
                return flag.isFalse();
            }
            if (overload == 1) {
                return flag.isFalse(code);
            }
            if (overload == 2) {
                return flag.isFalse(code, message);
            }
        }
        throw new AssertionError(operation + ": " + overload);
    }

    private static Validator<Boolean> booleanTemplate(String operation, int overload, String code, String message) {
        return registerBooleanConstraint(capturedBooleanBuilder(), operation, overload, code, message).build();
    }

    private static String defaultBooleanMessage(String operation) {
        Boolean failing = Boolean.valueOf(!"isTrue".equals(operation));
        ValidationError error = assertSingleErrorAt(
                booleanTemplate(operation, 0, "unused", "Unused").validate(failing),
                "#",
                operation
        );
        assertNonblankMessage(error);
        return error.getMessage();
    }

    private static List<ValidationError> validateBooleanAtScope(
            Validator<Boolean> validator,
            boolean fieldScope,
            Boolean value
    ) {
        if (!fieldScope) {
            return validator.validate(value);
        }
        return Validator.builder(BooleanInput.class)
                .booleanField(
                        "enabled",
                        BooleanInput::getBoxed,
                        flag -> flag.include(validator)
                )
                .build()
                .validate(new BooleanInput(value));
    }

    private static final class BooleanInput {
        private final Boolean value;

        private BooleanInput(Boolean value) {
            this.value = value;
        }

        private Boolean getBoxed() {
            return value;
        }

        private boolean isPrimitive() {
            return Boolean.TRUE.equals(value);
        }
    }

    private static final String ALL_FIELD_POSITIVE_CLIENT = "import java.util.*;\n"
            + "import java.math.*;\n"
            + "import java.time.*;\n"
            + "import java.util.function.*;\n"
            + "import org.zeplinko.commons.lang.ext.util.validation.Validator;\n"
            + "public class BuilderClient {\n"
            + "enum SampleEnum { READY, OTHER }\n"
            + "static class Fields {\n"
            + "StringBuilder v0() { return null; }\n"
            + "Character v1() { return null; }\n"
            + "Integer v2() { return null; }\n"
            + "Byte v3() { return null; }\n"
            + "Short v4() { return null; }\n"
            + "Long v5() { return null; }\n"
            + "BigInteger v6() { return null; }\n"
            + "Float v7() { return null; }\n"
            + "Double v8() { return null; }\n"
            + "BigDecimal v9() { return null; }\n"
            + "SampleEnum v10() { return null; }\n"
            + "Optional<String> v11() { return null; }\n"
            + "OptionalInt v12() { return null; }\n"
            + "OptionalLong v13() { return null; }\n"
            + "OptionalDouble v14() { return null; }\n"
            + "List<String> v15() { return null; }\n"
            + "String[] v16() { return null; }\n"
            + "LinkedHashMap<String, String> v17() { return null; }\n"
            + "boolean[] v18() { return null; }\n"
            + "char[] v19() { return null; }\n"
            + "byte[] v20() { return null; }\n"
            + "short[] v21() { return null; }\n"
            + "int[] v22() { return null; }\n"
            + "long[] v23() { return null; }\n"
            + "float[] v24() { return null; }\n"
            + "double[] v25() { return null; }\n"
            + "Instant v26() { return null; }\n"
            + "LocalDate v27() { return null; }\n"
            + "LocalDateTime v28() { return null; }\n"
            + "OffsetDateTime v29() { return null; }\n"
            + "ZonedDateTime v30() { return null; }\n"
            + "}\n"
            + "static class Primitives {\n"
            + "char letter() { return 'A'; } byte b() { return 18; } short s() { return 18; }\n"
            + "int i() { return 18; } long l() { return 18L; } float f() { return 18f; } double d() { return 18d; }\n"
            + "}\n"
            + "static void primitiveAndSetClients() {\n"
            + "Validator.builder(Primitives.class)\n"
            + ".charField(\"c\", Primitives::letter, c -> c.isLetter())\n"
            + ".byteField(\"b\", Primitives::b, n -> n.min((byte)18))\n"
            + ".shortField(\"s\", Primitives::s, n -> n.min((short)18))\n"
            + ".intField(\"i\", Primitives::i, n -> n.min(18))\n"
            + ".longField(\"l\", Primitives::l, n -> n.min(18L))\n"
            + ".floatField(\"f\", Primitives::f, n -> n.min(18f).finite())\n"
            + ".doubleField(\"d\", Primitives::d, n -> n.min(18d).finite()).build();\n"
            + "Validator.builder(Fields.class).iterableField(\"set\", ignored -> new LinkedHashSet<String>(), set -> {\n"
            + "set.custom((values, errors) -> { LinkedHashSet<String> exact = values; });\n"
            + "set.validateEach(value -> { Validator.Builder<String> exact = value; });\n"
            + "});\n"
            + "}\n"
            + "static void configure() {\n"
            + "Validator.Builder<Fields> parent = Validator.builder(Fields.class);\n"
            + "Validator.Builder<Fields> p0 = parent.charSequenceField(\"value\", Fields::v0, child -> {\n"
            + "Validator.CharSequenceValidatorBuilder<StringBuilder> typed = child;\n"
            + "child.custom((value, errors) -> { StringBuilder whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.CharSequenceValidatorBuilder<StringBuilder> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.CharSequenceValidatorBuilder<StringBuilder> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p1 = parent.charField(\"value\", Fields::v1, child -> {\n"
            + "Validator.CharacterValidatorBuilder typed = child;\n"
            + "child.custom((value, errors) -> { Character whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.CharacterValidatorBuilder scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.CharacterValidatorBuilder scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p2 = parent.intField(\"value\", Fields::v2, child -> {\n"
            + "Validator.NumericValidatorBuilder<Integer> typed = child;\n"
            + "child.custom((value, errors) -> { Integer whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.NumericValidatorBuilder<Integer> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.NumericValidatorBuilder<Integer> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p3 = parent.byteField(\"value\", Fields::v3, child -> {\n"
            + "Validator.NumericValidatorBuilder<Byte> typed = child;\n"
            + "child.custom((value, errors) -> { Byte whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.NumericValidatorBuilder<Byte> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.NumericValidatorBuilder<Byte> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p4 = parent.shortField(\"value\", Fields::v4, child -> {\n"
            + "Validator.NumericValidatorBuilder<Short> typed = child;\n"
            + "child.custom((value, errors) -> { Short whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.NumericValidatorBuilder<Short> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.NumericValidatorBuilder<Short> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p5 = parent.longField(\"value\", Fields::v5, child -> {\n"
            + "Validator.NumericValidatorBuilder<Long> typed = child;\n"
            + "child.custom((value, errors) -> { Long whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.NumericValidatorBuilder<Long> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.NumericValidatorBuilder<Long> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p6 = parent.bigIntegerField(\"value\", Fields::v6, child -> {\n"
            + "Validator.NumericValidatorBuilder<BigInteger> typed = child;\n"
            + "child.custom((value, errors) -> { BigInteger whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.NumericValidatorBuilder<BigInteger> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.NumericValidatorBuilder<BigInteger> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p7 = parent.floatField(\"value\", Fields::v7, child -> {\n"
            + "Validator.FloatingPointValidatorBuilder<Float> typed = child;\n"
            + "child.custom((value, errors) -> { Float whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.FloatingPointValidatorBuilder<Float> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.FloatingPointValidatorBuilder<Float> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p8 = parent.doubleField(\"value\", Fields::v8, child -> {\n"
            + "Validator.FloatingPointValidatorBuilder<Double> typed = child;\n"
            + "child.custom((value, errors) -> { Double whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.FloatingPointValidatorBuilder<Double> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.FloatingPointValidatorBuilder<Double> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p9 = parent.decimalField(\"value\", Fields::v9, child -> {\n"
            + "Validator.DecimalValidatorBuilder typed = child;\n"
            + "child.custom((value, errors) -> { BigDecimal whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.DecimalValidatorBuilder scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.DecimalValidatorBuilder scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p10 = parent.enumField(\"value\", Fields::v10, child -> {\n"
            + "Validator.EnumValidatorBuilder<SampleEnum> typed = child;\n"
            + "child.custom((value, errors) -> { SampleEnum whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.EnumValidatorBuilder<SampleEnum> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.EnumValidatorBuilder<SampleEnum> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p11 = parent.optionalField(\"value\", Fields::v11, child -> {\n"
            + "Validator.OptionalValidatorBuilder<Optional<String>, String, Validator.Builder<String>> typed = child;\n"
            + "child.custom((value, errors) -> { Optional<String> whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.OptionalValidatorBuilder<Optional<String>, String, Validator.Builder<String>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.OptionalValidatorBuilder<Optional<String>, String, Validator.Builder<String>> scoped = branch; }));\n"
            + "child.presentValue(value -> { Validator.Builder<String> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p12 = parent.optionalIntField(\"value\", Fields::v12, child -> {\n"
            + "Validator.OptionalValidatorBuilder<OptionalInt, Integer, Validator.NumericValidatorBuilder<Integer>> typed = child;\n"
            + "child.custom((value, errors) -> { OptionalInt whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.OptionalValidatorBuilder<OptionalInt, Integer, Validator.NumericValidatorBuilder<Integer>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.OptionalValidatorBuilder<OptionalInt, Integer, Validator.NumericValidatorBuilder<Integer>> scoped = branch; }));\n"
            + "child.presentValue(value -> { Validator.NumericValidatorBuilder<Integer> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p13 = parent.optionalLongField(\"value\", Fields::v13, child -> {\n"
            + "Validator.OptionalValidatorBuilder<OptionalLong, Long, Validator.NumericValidatorBuilder<Long>> typed = child;\n"
            + "child.custom((value, errors) -> { OptionalLong whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.OptionalValidatorBuilder<OptionalLong, Long, Validator.NumericValidatorBuilder<Long>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.OptionalValidatorBuilder<OptionalLong, Long, Validator.NumericValidatorBuilder<Long>> scoped = branch; }));\n"
            + "child.presentValue(value -> { Validator.NumericValidatorBuilder<Long> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p14 = parent.optionalDoubleField(\"value\", Fields::v14, child -> {\n"
            + "Validator.OptionalValidatorBuilder<OptionalDouble, Double, Validator.FloatingPointValidatorBuilder<Double>> typed = child;\n"
            + "child.custom((value, errors) -> { OptionalDouble whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.OptionalValidatorBuilder<OptionalDouble, Double, Validator.FloatingPointValidatorBuilder<Double>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.OptionalValidatorBuilder<OptionalDouble, Double, Validator.FloatingPointValidatorBuilder<Double>> scoped = branch; }));\n"
            + "child.presentValue(value -> { Validator.FloatingPointValidatorBuilder<Double> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p15 = parent.iterableField(\"value\", Fields::v15, child -> {\n"
            + "Validator.ContainerValidatorBuilder<List<String>, String, Validator.Builder<String>> typed = child;\n"
            + "child.custom((value, errors) -> { List<String> whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<List<String>, String, Validator.Builder<String>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<List<String>, String, Validator.Builder<String>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.Builder<String> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p16 = parent.arrayField(\"value\", Fields::v16, child -> {\n"
            + "Validator.ContainerValidatorBuilder<String[], String, Validator.Builder<String>> typed = child;\n"
            + "child.custom((value, errors) -> { String[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<String[], String, Validator.Builder<String>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<String[], String, Validator.Builder<String>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.Builder<String> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p17 = parent.mapField(\"value\", Fields::v17, child -> {\n"
            + "Validator.ContainerValidatorBuilder<LinkedHashMap<String, String>, Map.Entry<String, String>, Validator.Builder<Map.Entry<String, String>>> typed = child;\n"
            + "child.custom((value, errors) -> { LinkedHashMap<String, String> whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<LinkedHashMap<String, String>, Map.Entry<String, String>, Validator.Builder<Map.Entry<String, String>>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<LinkedHashMap<String, String>, Map.Entry<String, String>, Validator.Builder<Map.Entry<String, String>>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.Builder<Map.Entry<String, String>> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p18 = parent.booleanArrayField(\"value\", Fields::v18, child -> {\n"
            + "Validator.ContainerValidatorBuilder<boolean[], Boolean, Validator.BooleanValidatorBuilder> typed = child;\n"
            + "child.custom((value, errors) -> { boolean[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<boolean[], Boolean, Validator.BooleanValidatorBuilder> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<boolean[], Boolean, Validator.BooleanValidatorBuilder> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.BooleanValidatorBuilder exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p19 = parent.charArrayField(\"value\", Fields::v19, child -> {\n"
            + "Validator.ContainerValidatorBuilder<char[], Character, Validator.CharacterValidatorBuilder> typed = child;\n"
            + "child.custom((value, errors) -> { char[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<char[], Character, Validator.CharacterValidatorBuilder> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<char[], Character, Validator.CharacterValidatorBuilder> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.CharacterValidatorBuilder exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p20 = parent.byteArrayField(\"value\", Fields::v20, child -> {\n"
            + "Validator.ContainerValidatorBuilder<byte[], Byte, Validator.NumericValidatorBuilder<Byte>> typed = child;\n"
            + "child.custom((value, errors) -> { byte[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<byte[], Byte, Validator.NumericValidatorBuilder<Byte>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<byte[], Byte, Validator.NumericValidatorBuilder<Byte>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.NumericValidatorBuilder<Byte> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p21 = parent.shortArrayField(\"value\", Fields::v21, child -> {\n"
            + "Validator.ContainerValidatorBuilder<short[], Short, Validator.NumericValidatorBuilder<Short>> typed = child;\n"
            + "child.custom((value, errors) -> { short[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<short[], Short, Validator.NumericValidatorBuilder<Short>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<short[], Short, Validator.NumericValidatorBuilder<Short>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.NumericValidatorBuilder<Short> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p22 = parent.intArrayField(\"value\", Fields::v22, child -> {\n"
            + "Validator.ContainerValidatorBuilder<int[], Integer, Validator.NumericValidatorBuilder<Integer>> typed = child;\n"
            + "child.custom((value, errors) -> { int[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<int[], Integer, Validator.NumericValidatorBuilder<Integer>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<int[], Integer, Validator.NumericValidatorBuilder<Integer>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.NumericValidatorBuilder<Integer> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p23 = parent.longArrayField(\"value\", Fields::v23, child -> {\n"
            + "Validator.ContainerValidatorBuilder<long[], Long, Validator.NumericValidatorBuilder<Long>> typed = child;\n"
            + "child.custom((value, errors) -> { long[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<long[], Long, Validator.NumericValidatorBuilder<Long>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<long[], Long, Validator.NumericValidatorBuilder<Long>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.NumericValidatorBuilder<Long> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p24 = parent.floatArrayField(\"value\", Fields::v24, child -> {\n"
            + "Validator.ContainerValidatorBuilder<float[], Float, Validator.FloatingPointValidatorBuilder<Float>> typed = child;\n"
            + "child.custom((value, errors) -> { float[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<float[], Float, Validator.FloatingPointValidatorBuilder<Float>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<float[], Float, Validator.FloatingPointValidatorBuilder<Float>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.FloatingPointValidatorBuilder<Float> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p25 = parent.doubleArrayField(\"value\", Fields::v25, child -> {\n"
            + "Validator.ContainerValidatorBuilder<double[], Double, Validator.FloatingPointValidatorBuilder<Double>> typed = child;\n"
            + "child.custom((value, errors) -> { double[] whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.ContainerValidatorBuilder<double[], Double, Validator.FloatingPointValidatorBuilder<Double>> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.ContainerValidatorBuilder<double[], Double, Validator.FloatingPointValidatorBuilder<Double>> scoped = branch; }));\n"
            + "child.validateEach(value -> { Validator.FloatingPointValidatorBuilder<Double> exact = value; });\n"
            + "});\n"
            + "Validator.Builder<Fields> p26 = parent.instantField(\"value\", Fields::v26, child -> {\n"
            + "Validator.TemporalValidatorBuilder<Instant> typed = child;\n"
            + "child.custom((value, errors) -> { Instant whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.TemporalValidatorBuilder<Instant> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.TemporalValidatorBuilder<Instant> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p27 = parent.localDateField(\"value\", Fields::v27, child -> {\n"
            + "Validator.TemporalValidatorBuilder<LocalDate> typed = child;\n"
            + "child.custom((value, errors) -> { LocalDate whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.TemporalValidatorBuilder<LocalDate> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.TemporalValidatorBuilder<LocalDate> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p28 = parent.localDateTimeField(\"value\", Fields::v28, child -> {\n"
            + "Validator.TemporalValidatorBuilder<LocalDateTime> typed = child;\n"
            + "child.custom((value, errors) -> { LocalDateTime whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.TemporalValidatorBuilder<LocalDateTime> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.TemporalValidatorBuilder<LocalDateTime> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p29 = parent.offsetDateTimeField(\"value\", Fields::v29, child -> {\n"
            + "Validator.TemporalValidatorBuilder<OffsetDateTime> typed = child;\n"
            + "child.custom((value, errors) -> { OffsetDateTime whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.TemporalValidatorBuilder<OffsetDateTime> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.TemporalValidatorBuilder<OffsetDateTime> scoped = branch; }));\n"
            + "});\n"
            + "Validator.Builder<Fields> p30 = parent.zonedDateTimeField(\"value\", Fields::v30, child -> {\n"
            + "Validator.TemporalValidatorBuilder<ZonedDateTime> typed = child;\n"
            + "child.custom((value, errors) -> { ZonedDateTime whole = value; })\n"
            + ".onlyIf(value -> true, guarded -> { Validator.TemporalValidatorBuilder<ZonedDateTime> scoped = guarded; })\n"
            + ".anyOf(options -> options.option(branch -> { Validator.TemporalValidatorBuilder<ZonedDateTime> scoped = branch; }));\n"
            + "});\n"
            + "}\n"
            + "}\n";

    // Breadth-first field pass: every remaining selector plus its first constraint
    // families.

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenARemainingFieldSelectorWhenRegisteringThenConfiguresOnceReturnsTheParentAndExtractsOncePerValidation(
            RemainingFieldCase<?> field
    ) {
        RemainingFields input = new RemainingFields(false);
        Object expected = field.getter.apply(input);
        AtomicInteger configurations = new AtomicInteger();
        AtomicReference<Object> observed = new AtomicReference<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        assertSame(parent, field.select(parent, "value", node -> {
            configurations.incrementAndGet();
            node.custom((value, errors) -> observed.set(value)).rule("selected.invalid", value -> false);
            assertTrue(Modifier.isPrivate(node.getClass().getModifiers()));
            assertTrue(Modifier.isFinal(node.getClass().getModifiers()));
            assertTrue(Validator.AbstractNodeBuilder.class.isAssignableFrom(node.getClass()));
            assertFalse(Validator.FieldSelection.class.isAssignableFrom(node.getClass()));
        }, false));
        Validator<RemainingFields> first = parent.build();
        Validator<RemainingFields> second = parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, input.extractions.get());
        assertSingleErrorAt(first.validate(input), "#.value", "selected.invalid");
        assertSame(expected, observed.get());
        assertEquals(1, input.extractions.get());
        assertSingleErrorAt(second.validate(input), "#.value", "selected.invalid");
        assertEquals(2, input.extractions.get());
        assertEquals(1, configurations.get());
        assertNoConfigurationState(first);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenAReachedNullForEachFieldFamilyWhenConstraintsRunThenUsesOwnErrorsInFreshTypedGuardsAndOptions(
            RemainingFieldCase<?> field
    ) {
        List<Validator.NodeBuilder<?, ?>> children = new ArrayList<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        field.select(parent, "value", children::add, true);
        Validator<RemainingFields> validator = parent.build();
        assertTrue(validator.validate(new RemainingFields(false)).isEmpty());
        List<ValidationError> errors = validator.validate(new RemainingFields(true));
        assertErrorsAt(
                errors,
                "#.value [" + field.code + "]",
                "#.value [" + field.code + "]",
                "#.value [anyOf.unsatisfied]"
        );
        ValidationError choice = errors.stream()
                .filter(error -> "anyOf.unsatisfied".equals(error.getCode()))
                .findFirst()
                .get();
        assertSingleErrorAt(anyOfOptionErrors(choice, 0), "#.value", field.code);
        assertAnyOfDiagnosticsImmutable(choice);
        assertSingleErrorAt(validator.validate(null), "#.value", "validation.skipped");
        assertEquals(1, children.size(), "Only the selector's common callback is recorded");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenInvalidNamesOrCallbacksForEachSelectorWhenRegisteringThenRejectsBeforeChildConfiguration(
            RemainingFieldCase<?> field
    ) {
        AtomicInteger callbacks = new AtomicInteger();
        for (String name : new String[] { null, "", "a.b", "a[0]", "#" }) {
            Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
            assertThrows(
                    RuntimeException.class,
                    () -> field.select(parent, name, node -> callbacks.incrementAndGet(), false)
            );
            assertTrue(parent.build().validate(null).isEmpty());
        }
        // Each public selector receives null directly; the test case forwards it
        // unchanged.
        assertThrows(
                RuntimeException.class,
                () -> field.select(Validator.builder(RemainingFields.class), "value", null, false)
        );
        assertThrows(
                RuntimeException.class,
                () -> field.selector.select(
                        Validator.builder(RemainingFields.class),
                        "value",
                        null,
                        node -> callbacks.incrementAndGet(),
                        false
                )
        );
        assertEquals(0, callbacks.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenAConfigurationOrExtractionFailureForEachSelectorWhenItOccursThenPreservesFailureTimingAndIndependentRules(
            RemainingFieldCase<?> field
    ) {
        RuntimeException failure = new IllegalStateException("Remaining field failure");
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        assertSame(failure, assertThrows(RuntimeException.class, () -> field.select(parent, "value", node -> {
            throw failure;
        }, false)));
        assertTrue(parent.build().validate(null).isEmpty());
        field.select(parent, "value", node -> node.notNull(), false);
        parent.rule("outside", value -> false);
        RemainingFields input = new RemainingFields(false);
        input.extractionFailure = failure;
        List<ValidationError> errors = parent.build().validate(input);
        assertErrorsAt(errors, "#.value [validation.executionFailed]", "# [outside]");
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(error, failure.getClass(), "Remaining field failure");
        assertEquals(1, input.extractions.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenRetainedBuildersForEachFieldFamilyWhenEditedAcrossOuterBuildsThenPreservesEarlierSnapshotsAndReportingPaths(
            RemainingFieldCase<?> field
    ) {
        AtomicReference<Validator.NodeBuilder<?, ?>> child = new AtomicReference<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        field.select(parent, "value", child::set, false);
        child.get().rule("before", value -> false);
        Validator<RemainingFields> first = parent.build();
        child.get().rule("after", value -> false);
        Validator<RemainingFields> second = parent.build();
        child.get().rule("unbuilt", value -> false);
        RemainingFields input = new RemainingFields(false);
        assertSingleErrorAt(first.validate(input), "#.value", "before");
        assertErrorsAt(second.validate(input), "#.value [before]", "#.value [after]");
        assertNoConfigurationState(first);
        assertNoConfigurationState(second);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingFieldCases")
    void givenSiblingSelectionsForEachFieldFamilyWhenOnlyOneChangesThenKeepsConfigurationAndPathsIndependent(
            RemainingFieldCase<?> field
    ) {
        AtomicReference<Validator.NodeBuilder<?, ?>> first = new AtomicReference<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        field.select(parent, "first", first::set, false);
        field.select(parent, "second", node -> node.notNull("second.required"), false);
        first.get().notNull("first.required");
        assertErrorsAt(
                parent.build().validate(new RemainingFields(true)),
                "#.first [first.required]",
                "#.second [second.required]"
        );
    }

    private interface RemainingSelector<V> {
        Validator.Builder<RemainingFields> select(
                Validator.Builder<RemainingFields> parent,
                String name,
                Function<? super RemainingFields, ? extends V> getter,
                Consumer<Validator.NodeBuilder<?, ?>> common,
                boolean constrained
        );
    }

    private static final class RemainingFieldCase<V> {
        private final String name;

        private final String code;

        private final Function<RemainingFields, V> getter;

        private final RemainingSelector<V> selector;

        private RemainingFieldCase(
                String name,
                String code,
                Function<RemainingFields, V> getter,
                RemainingSelector<V> selector
        ) {
            this.name = name;
            this.code = code;
            this.getter = getter;
            this.selector = selector;
        }

        private Validator.Builder<RemainingFields> select(
                Validator.Builder<RemainingFields> parent,
                String path,
                Consumer<Validator.NodeBuilder<?, ?>> common,
                boolean constrained
        ) {
            return selector.select(parent, path, input -> {
                input.extractions.incrementAndGet();
                if (input.extractionFailure != null) {
                    throw input.extractionFailure;
                }
                return getter.apply(input);
            }, common, constrained);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static <V> RemainingFieldCase<V> fieldCase(
            String name,
            String code,
            Function<RemainingFields, V> getter,
            RemainingSelector<V> selector
    ) {
        return new RemainingFieldCase<>(name, code, getter, selector);
    }

    private static <T, B extends Validator.NodeBuilder<T, B>> void configureRemainingNode(
            B node,
            Consumer<? super B> primary,
            Consumer<Validator.NodeBuilder<?, ?>> common,
            boolean constrained
    ) {
        if (constrained) {
            primary.accept(node);
            node.onlyIf(value -> true, primary).anyOf(options -> options.option(primary));
        }
        common.accept(node);
    }

    private enum RemainingState {
        READY,
        OTHER
    }

    private static final class UnprintableKey {
        @Override
        public String toString() {
            throw new AssertionError("Map keys must never be stringified");
        }
    }

    private static LinkedHashMap<UnprintableKey, String> remainingMap() {
        LinkedHashMap<UnprintableKey, String> result = new LinkedHashMap<>();
        result.put(new UnprintableKey(), "a");
        result.put(new UnprintableKey(), null);
        return result;
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("remainingNumericMinCases")
    void givenEachNumericRepresentationWhenApplyingMinThenPreservesBoundariesPrecisionMetadataAndNullFailures(
            NumericMinCase<?> test,
            int overload
    ) {
        test.verify(overload);
    }

    private static final class NumericMinCase<N extends Number> {
        private final String name;

        private final N bound;

        private final List<N> values;

        private final Supplier<Validator.NumericRules<N, ?>> factory;

        private NumericMinCase(String name, N bound, List<N> values, Supplier<Validator.NumericRules<N, ?>> factory) {
            this.name = name;
            this.bound = bound;
            this.values = values;
            this.factory = factory;
        }

        private void verify(int overload) {
            Validator.NumericRules<N, ?> node = factory.get();
            Object returned = node.onlyIf(value -> true, scoped -> {
                if (overload == 0) {
                    assertSame(scoped, scoped.min(bound));
                } else if (overload == 1) {
                    assertSame(scoped, scoped.min(bound, "minimum.custom"));
                } else {
                    assertSame(scoped, scoped.min(bound, "minimum.custom", "\t \n"));
                }
            });
            assertSame(node, returned);
            Validator<N> template = node.build();
            for (int i = 0; i < values.size(); i++) {
                List<ValidationError> errors = template.validate(values.get(i));
                if (i >= 2) {
                    assertTrue(errors.isEmpty());
                } else {
                    ValidationError error = assertSingleErrorAt(errors, "#", overload == 0 ? "min" : "minimum.custom");
                    assertEquals(Collections.singletonMap("min", bound), error.getAttributes());
                    assertImmutableAttributes(error);
                    if (overload == 2) {
                        assertEquals("\t \n", error.getMessage());
                    } else {
                        assertNonblankMessage(error);
                    }
                }
            }
            assertNoConfigurationState(template);
            assertThrows(RuntimeException.class, () -> factory.get().min(null).build());
            assertThrows(RuntimeException.class, () -> factory.get().min(bound, null).build());
            assertThrows(RuntimeException.class, () -> factory.get().min(bound, "code", null).build());
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenFloatingPointMinWhenTheValueIsNaNThenRejectsItWhileOrderingInfinitiesNormally(boolean singlePrecision) {
        if (singlePrecision) {
            AtomicReference<Validator.FloatingPointValidatorBuilder<Float>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).floatField("value", RemainingFields::v7, node::set);
            Validator<Float> template = node.get().min(0f).build();
            assertSingleErrorAt(template.validate(Float.NaN), "#", "min");
            assertSingleErrorAt(template.validate(Float.NEGATIVE_INFINITY), "#", "min");
            assertTrue(template.validate(Float.POSITIVE_INFINITY).isEmpty());
        } else {
            AtomicReference<Validator.FloatingPointValidatorBuilder<Double>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).doubleField("value", RemainingFields::v8, node::set);
            Validator<Double> template = node.get().min(0d).build();
            assertSingleErrorAt(template.validate(Double.NaN), "#", "min");
            assertSingleErrorAt(template.validate(Double.NEGATIVE_INFINITY), "#", "min");
            assertTrue(template.validate(Double.POSITIVE_INFINITY).isEmpty());
        }
    }

    @ParameterizedTest(name = "float={0}, overload={1}")
    @MethodSource("finiteOverloads")
    void givenFloatingPointFiniteConstraintsWhenValidatingThenRejectsNullNaNAndInfinitiesWithOwnMetadata(
            boolean singlePrecision,
            int overload
    ) {
        if (singlePrecision) {
            AtomicReference<Validator.FloatingPointValidatorBuilder<Float>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).floatField("value", RemainingFields::v7, node::set);
            applyFinite(node.get(), overload);
            Validator<Float> template = node.get().build();
            for (Float value : new Float[] { null, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY }) {
                assertFiniteFailure(template.validate(value), overload);
            }
            assertTrue(template.validate(0f).isEmpty());
            assertTrue(template.validate(Float.MAX_VALUE).isEmpty());
        } else {
            AtomicReference<Validator.FloatingPointValidatorBuilder<Double>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).doubleField("value", RemainingFields::v8, node::set);
            applyFinite(node.get(), overload);
            Validator<Double> template = node.get().build();
            for (Double value : new Double[] { null, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY }) {
                assertFiniteFailure(template.validate(value), overload);
            }
            assertTrue(template.validate(0d).isEmpty());
            assertTrue(template.validate(Double.MAX_VALUE).isEmpty());
        }
    }

    private static <N extends Number, B extends Validator.FiniteRules<N, B>> void applyFinite(B node, int overload) {
        if (overload == 0) {
            assertSame(node, node.finite());
        } else if (overload == 1) {
            assertSame(node, node.finite("finite.custom"));
        } else {
            assertSame(node, node.finite("finite.custom", "\t \n"));
        }
    }

    private static void assertFiniteFailure(List<ValidationError> errors, int overload) {
        ValidationError error = assertSingleErrorAt(errors, "#", overload == 0 ? "finite" : "finite.custom");
        assertEmptyImmutableAttributes(error);
        if (overload == 2) {
            assertEquals("\t \n", error.getMessage());
        } else {
            assertNonblankMessage(error);
        }
    }

    private static Stream<Arguments> finiteOverloads() {
        return Stream.of(false, true)
                .flatMap(
                        single -> Stream.of(Arguments.of(single, 0), Arguments.of(single, 1), Arguments.of(single, 2))
                );
    }

    @ParameterizedTest
    @MethodSource("remainingCharacters")
    void givenCharacterClassificationWhenValidatingThenRecognizesUnicodeLettersAndRejectsNullDigitsAndPunctuation(
            Character value,
            boolean letter
    ) {
        AtomicReference<Validator.CharacterValidatorBuilder> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).charField("value", RemainingFields::v1, node::set);
        Validator<Character> template = node.get().isLetter().build();
        if (letter) {
            assertTrue(template.validate(value).isEmpty());
        } else {
            assertSingleErrorAt(template.validate(value), "#", "isLetter");
        }
    }

    private static Stream<Arguments> remainingCharacters() {
        return Stream.of(
                Arguments.of(null, false),
                Arguments.of('A', true),
                Arguments.of('\u03a9', true),
                Arguments.of('\u4e2d', true),
                Arguments.of('7', false),
                Arguments.of('?', false)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenCharacterLetterOverloadsWhenNullOrNonLettersAreValidatedThenPreservesOverridesAndOrdinaryConstraintErrors(
            int overload
    ) {
        AtomicReference<Validator.CharacterValidatorBuilder> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).charField("value", RemainingFields::v1, node::set);
        if (overload == 0) {
            assertSame(node.get(), node.get().isLetter());
        } else if (overload == 1) {
            assertSame(node.get(), node.get().isLetter("letter.custom"));
        } else {
            assertSame(node.get(), node.get().isLetter("letter.custom", "\t \n"));
        }
        Validator<Character> template = node.get().build();
        for (Character value : new Character[] { null, '7' }) {
            ValidationError error = assertSingleErrorAt(
                    template.validate(value),
                    "#",
                    overload == 0 ? "isLetter" : "letter.custom"
            );
            assertEmptyImmutableAttributes(error);
            if (overload == 2) {
                assertEquals("\t \n", error.getMessage());
            } else {
                assertNonblankMessage(error);
            }
        }
        assertThrows(RuntimeException.class, () -> node.get().isLetter(null).build());
        assertThrows(RuntimeException.class, () -> node.get().isLetter("code", null).build());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenAllowedValuesForCharactersAndEnumsWhenTheCallerCollectionChangesThenRetainsItsSnapshotAndRejectsNull(
            int overload
    ) {
        AtomicReference<Validator.CharacterValidatorBuilder> characters = new AtomicReference<>();
        AtomicReference<Validator.EnumValidatorBuilder<RemainingState>> states = new AtomicReference<>();
        Validator.builder(RemainingFields.class)
                .charField("c", RemainingFields::v1, characters::set)
                .enumField("e", RemainingFields::v10, states::set);
        List<Character> allowedCharacters = new ArrayList<>(Collections.singletonList('A'));
        List<RemainingState> allowedStates = new ArrayList<>(Collections.singletonList(RemainingState.READY));
        applyOneOf(characters.get(), allowedCharacters, overload);
        applyOneOf(states.get(), allowedStates, overload);
        Validator<Character> characterTemplate = characters.get().build();
        Validator<RemainingState> stateTemplate = states.get().build();
        allowedCharacters.clear();
        allowedStates.clear();
        assertTrue(characterTemplate.validate('A').isEmpty());
        assertTrue(stateTemplate.validate(RemainingState.READY).isEmpty());
        for (
            List<ValidationError> errors : Arrays.asList(
                    characterTemplate.validate(null),
                    characterTemplate.validate('B'),
                    stateTemplate.validate(null),
                    stateTemplate.validate(RemainingState.OTHER)
            )
        ) {
            ValidationError error = assertSingleErrorAt(errors, "#", overload == 0 ? "oneOf" : "allowed.custom");
            assertImmutableAttributes(error);
            assertTrue(
                    error.getAttributes().values().stream().anyMatch(value -> value instanceof Collection<?>),
                    "Allowed-values metadata is retained"
            );
            for (Object value : error.getAttributes().values()) {
                if (value instanceof Collection<?>) {
                    assertThrows(UnsupportedOperationException.class, () -> ((Collection<?>) value).add(null));
                }
            }
            if (overload == 2) {
                assertEquals("\t \n", error.getMessage());
            } else {
                assertNonblankMessage(error);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenExplicitNullMembershipWhenTheCallerCollectionChangesThenRetainsNullPermissionAndKeepsNotNullIndependent(
            int overload
    ) {
        AtomicReference<Validator.CharacterValidatorBuilder> characters = new AtomicReference<>();
        AtomicReference<Validator.EnumValidatorBuilder<RemainingState>> states = new AtomicReference<>();
        Validator.builder(RemainingFields.class)
                .charField("c", RemainingFields::v1, characters::set)
                .enumField("e", RemainingFields::v10, states::set);
        List<Character> allowedCharacters = new ArrayList<>(Arrays.asList(null, 'A'));
        List<RemainingState> allowedStates = new ArrayList<>(Arrays.asList(null, RemainingState.READY));
        applyOneOf(characters.get(), allowedCharacters, overload);
        applyOneOf(states.get(), allowedStates, overload);
        allowedCharacters.clear();
        allowedStates.clear();
        Validator<Character> characterTemplate = characters.get().build();
        Validator<RemainingState> stateTemplate = states.get().build();
        assertTrue(characterTemplate.validate(null).isEmpty());
        assertTrue(stateTemplate.validate(null).isEmpty());
        assertTrue(characterTemplate.validate('A').isEmpty());
        assertTrue(stateTemplate.validate(RemainingState.READY).isEmpty());
        String code = overload == 0 ? "oneOf" : "allowed.custom";
        assertSingleErrorAt(characterTemplate.validate('B'), "#", code);
        assertSingleErrorAt(stateTemplate.validate(RemainingState.OTHER), "#", code);
        characters.get().notNull();
        states.get().notNull();
        assertSingleErrorAt(characters.get().build().validate(null), "#", "notNull");
        assertSingleErrorAt(states.get().build().validate(null), "#", "notNull");
        assertTrue(characterTemplate.validate(null).isEmpty());
        assertTrue(stateTemplate.validate(null).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenANullAllowedValuesCollectionWhenRegisteringOneOfThenRejectsConfiguration(int overload) {
        AtomicReference<Validator.CharacterValidatorBuilder> characters = new AtomicReference<>();
        Validator.builder(RemainingFields.class).charField("c", RemainingFields::v1, characters::set);
        assertThrows(RuntimeException.class, () -> applyOneOf(characters.get(), null, overload));
    }

    @ParameterizedTest(name = "{0}, facade={1}, overload={2}")
    @MethodSource("invalidOneOfMetadata")
    void givenInvalidOneOfMetadataWhenConfiguringThenRejectsNoLaterThanBuildAndLeavesTheBuilderUsable(
            String description,
            String facade,
            int overload,
            String code,
            String message
    ) {
        if ("character".equals(facade)) {
            AtomicReference<Validator.CharacterValidatorBuilder> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).charField("value", RemainingFields::v1, node::set);
            assertInvalidOneOfMetadata(node.get(), 'A', overload, code, message, description);
        } else {
            AtomicReference<Validator.EnumValidatorBuilder<RemainingState>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).enumField("value", RemainingFields::v10, node::set);
            assertInvalidOneOfMetadata(node.get(), RemainingState.READY, overload, code, message, description);
        }
    }

    private static Stream<Arguments> invalidOneOfMetadata() {
        List<Arguments> cases = new ArrayList<>();
        String[] invalidCodes = { null, "", " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" };
        for (String facade : Arrays.asList("character", "enum")) {
            for (int overload : new int[] { 1, 2 }) {
                for (int index = 0; index < invalidCodes.length; index++) {
                    cases.add(Arguments.of("invalid code " + index, facade, overload, invalidCodes[index], "Message"));
                }
            }
            cases.add(Arguments.of("null message", facade, 2, "allowed.custom", null));
        }
        return cases.stream();
    }

    private static <T, B extends Validator.AllowedValuesRules<T, B>> void assertInvalidOneOfMetadata(
            B node,
            T allowedValue,
            int overload,
            String code,
            String message,
            String description
    ) {
        assertThrows(RuntimeException.class, () -> {
            if (overload == 1) {
                node.oneOf(Collections.singletonList(allowedValue), code);
            } else {
                node.oneOf(Collections.singletonList(allowedValue), code, message);
            }
            node.build();
        }, description);
        Validator<T> recovered = node.build();
        assertTrue(recovered.validate(allowedValue).isEmpty());
        assertTrue(recovered.validate(null).isEmpty(), "Rejected metadata must not register a partial constraint");
    }

    private static <T, B extends Validator.AllowedValuesRules<T, B>> void applyOneOf(
            B node,
            Collection<? extends T> allowed,
            int overload
    ) {
        if (overload == 0) {
            assertSame(node, node.oneOf(allowed));
        } else if (overload == 1) {
            assertSame(node, node.oneOf(allowed, "allowed.custom"));
        } else {
            assertSame(node, node.oneOf(allowed, "allowed.custom", "\t \n"));
        }
    }

    @Test
    void givenAMutableCharSequenceWhenItChangesBetweenCallsThenReadsTheCurrentContentAndKeepsTheDeclaredSubtype() {
        AtomicReference<Validator.CharSequenceValidatorBuilder<StringBuilder>> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).charSequenceField("text", RemainingFields::v0, node::set);
        Validator<StringBuilder> template = node.get()
                .notEmpty()
                .rule(value -> value == null || value.capacity() >= 0)
                .build();
        StringBuilder value = new StringBuilder();
        assertSingleErrorAt(template.validate(value), "#", "notEmpty");
        value.append("x");
        assertTrue(template.validate(value).isEmpty());
        assertSingleErrorAt(template.validate(null), "#", "notEmpty");
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("remainingBeforeCases")
    void givenEachTemporalRepresentationWhenApplyingBeforeThenPreservesStrictOrderingBoundMetadataAndNullFailures(
            TemporalBeforeCase<?> test,
            int overload
    ) {
        test.verify(overload);
    }

    private static final class TemporalBeforeCase<T extends TemporalAccessor> {
        private final String name;

        private final T bound;

        private final List<T> values;

        private final Supplier<Validator.TemporalRules<T, ?>> factory;

        private TemporalBeforeCase(
                String name,
                T bound,
                List<T> values,
                Supplier<Validator.TemporalRules<T, ?>> factory
        ) {
            this.name = name;
            this.bound = bound;
            this.values = values;
            this.factory = factory;
        }

        private void verify(int overload) {
            Validator.TemporalRules<T, ?> node = factory.get();
            if (overload == 0) {
                assertSame(node, node.before(bound));
            } else if (overload == 1) {
                assertSame(node, node.before(bound, "before.custom"));
            } else {
                assertSame(node, node.before(bound, "before.custom", "\t \n"));
            }
            Validator<T> template = node.build();
            for (int i = 0; i < values.size(); i++) {
                List<ValidationError> errors = template.validate(values.get(i));
                if (i == 1) {
                    assertTrue(errors.isEmpty());
                } else {
                    ValidationError error = assertSingleErrorAt(
                            errors,
                            "#",
                            overload == 0 ? "before" : "before.custom"
                    );
                    assertTrue(error.getAttributes().containsValue(bound));
                    assertImmutableAttributes(error);
                    if (overload == 2) {
                        assertEquals("\t \n", error.getMessage());
                    } else {
                        assertNonblankMessage(error);
                    }
                }
            }
            assertThrows(RuntimeException.class, () -> factory.get().before(null).build());
            assertThrows(RuntimeException.class, () -> factory.get().before(bound, null).build());
            assertThrows(RuntimeException.class, () -> factory.get().before(bound, "code", null).build());
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("remainingContainerCases")
    void givenEachContainerKindWhenValidatingMembersThenConfiguresOneMemberTemplateAndReportsEncounterIndexes(
            String kind
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger members = new AtomicInteger();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        selectRemainingMembers(parent, kind, member -> {
            configurations.incrementAndGet();
            member.rule("member.invalid", value -> {
                members.incrementAndGet();
                return false;
            });
        });
        Validator<RemainingFields> first = parent.build();
        parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, members.get());
        RemainingFields input = new RemainingFields(false);
        assertErrorsAt(first.validate(input), "#.items[0] [member.invalid]", "#.items[1] [member.invalid]");
        assertEquals(2, members.get());
        assertEquals(1, input.extractions.get());
        RemainingFields empty = new RemainingFields(false);
        empty.emptyContainers = true;
        assertSingleErrorAt(first.validate(new RemainingFields(true)), "#.items", "validation.skipped");
        assertTrue(first.validate(empty).isEmpty());
        assertEquals(2, members.get());
        assertEquals(1, configurations.get());
        assertSingleErrorAt(first.validate(null), "#.items", "validation.skipped");
        assertNoConfigurationState(first);
    }

    @Test
    void givenMapEntryValidationWhenAValueIsNullThenUsesTheEntryIndexAndNeverFormatsTheKey() {
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .mapField(
                        "items",
                        RemainingFields::v17,
                        map -> map.validateEach(
                                entry -> entry.field("value", Map.Entry::getValue, value -> value.notNull())
                        )
                )
                .build();
        assertSingleErrorAt(validator.validate(new RemainingFields(false)), "#.items[1].value", "notNull");
    }

    @Test
    void givenNullContainerWithWholeNodeAndMemberRulesWhenValidatingThenPreservesTheConstraintErrorAndOneBlockedTraversal() {
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .intArrayField(
                        "items",
                        RemainingFields::v22,
                        array -> array.notEmpty().validateEach(number -> number.min(18))
                )
                .build();
        assertErrorsAt(
                validator.validate(new RemainingFields(true)),
                "#.items [notEmpty]",
                "#.items [validation.skipped]"
        );
        assertSingleErrorAt(validator.validate(null), "#.items", "validation.skipped");
        RemainingFields empty = new RemainingFields(false);
        empty.emptyContainers = true;
        assertSingleErrorAt(validator.validate(empty), "#.items", "notEmpty");
        assertSingleErrorAt(validator.validate(new RemainingFields(false)), "#.items[1]", "min");
    }

    @Test
    void givenPrimitiveArrayMembersWhenUsingTheirSpecializedConstraintsThenPreservesExactElementFacadeAndAdapterPairings() {
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .booleanArrayField("booleans", RemainingFields::v18, array -> array.validateEach(flag -> flag.isTrue()))
                .charArrayField(
                        "characters",
                        RemainingFields::v19,
                        array -> array.validateEach(letter -> letter.isLetter())
                )
                .byteArrayField(
                        "bytes",
                        RemainingFields::v20,
                        array -> array.validateEach(number -> number.min((byte) 18))
                )
                .shortArrayField(
                        "shorts",
                        RemainingFields::v21,
                        array -> array.validateEach(number -> number.min((short) 18))
                )
                .intArrayField("integers", RemainingFields::v22, array -> array.validateEach(number -> number.min(18)))
                .longArrayField("longs", RemainingFields::v23, array -> array.validateEach(number -> number.min(18L)))
                .floatArrayField(
                        "floats",
                        RemainingFields::v24,
                        array -> array.validateEach(number -> number.min(18f).finite())
                )
                .doubleArrayField(
                        "doubles",
                        RemainingFields::v25,
                        array -> array.validateEach(number -> number.min(18d).finite())
                )
                .build();
        assertErrorsAt(
                validator.validate(new RemainingFields(false)),
                "#.booleans[1] [isTrue]",
                "#.characters[1] [isLetter]",
                "#.bytes[1] [min]",
                "#.shorts[1] [min]",
                "#.integers[1] [min]",
                "#.longs[1] [min]",
                "#.floats[1] [min]",
                "#.doubles[1] [min]"
        );
    }

    @Test
    void givenRetainedArrayMemberRulesWhenEditedBetweenBuildsThenSnapshotsTheMemberTemplateAtTheOuterBuild() {
        AtomicReference<Validator.NumericValidatorBuilder<Integer>> member = new AtomicReference<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class)
                .intArrayField(
                        "items",
                        RemainingFields::v22,
                        array -> array.validateEach(member::set)
                );
        member.get().min(10);
        Validator<RemainingFields> first = parent.build();
        member.get().rule("after", value -> false);
        Validator<RemainingFields> second = parent.build();
        assertSingleErrorAt(first.validate(new RemainingFields(false)), "#.items[1]", "min");
        assertErrorsAt(
                second.validate(new RemainingFields(false)),
                "#.items[1] [min]",
                "#.items[0] [after]",
                "#.items[1] [after]"
        );
        assertNoConfigurationState(second);
    }

    @ParameterizedTest
    @ValueSource(strings = { "optionalField", "optionalIntField", "optionalLongField", "optionalDoubleField" })
    void givenEachOptionalKindWhenUnwrappingThenConfiguresOnceAndReportsAtTheOptionalPathWithoutAValueSegment(
            String kind
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicReference<Validator.NodeBuilder<?, ?>> captured = new AtomicReference<>();
        Validator.Builder<RemainingFields> parent = Validator.builder(RemainingFields.class);
        selectRemainingOptional(parent, kind, node -> {
            configurations.incrementAndGet();
            captured.set(node);
            node.rule("inner.invalid", value -> false);
        });
        Validator<RemainingFields> first = parent.build();
        parent.build();
        assertEquals(1, configurations.get());
        assertSingleErrorAt(first.validate(new RemainingFields(false)), "#.optional", "inner.invalid");
        assertErrorsAt(
                first.validate(new RemainingFields(true)),
                "#.optional [isPresent]",
                "#.optional [validation.skipped]"
        );
        RemainingFields empty = new RemainingFields(false);
        empty.emptyOptionals = true;
        assertErrorsAt(first.validate(empty), "#.optional [isPresent]", "#.optional [validation.skipped]");
        captured.get().rule("after", value -> false);
        Validator<RemainingFields> second = parent.build();
        assertSingleErrorAt(first.validate(new RemainingFields(false)), "#.optional", "inner.invalid");
        assertErrorsAt(second.validate(new RemainingFields(false)), "#.optional [inner.invalid]", "#.optional [after]");
        assertSingleErrorAt(second.validate(null), "#.optional", "validation.skipped");
        assertEquals(1, configurations.get());
        assertNoConfigurationState(second);
    }

    @Test
    void givenPrimitiveOptionalValuesWhenApplyingNumericRulesThenUsesTheirNumericValueFacades() {
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .optionalIntField(
                        "integer",
                        RemainingFields::v12,
                        value -> value.presentValue(number -> number.min(19))
                )
                .optionalLongField("long", RemainingFields::v13, value -> value.presentValue(number -> number.min(19L)))
                .optionalDoubleField(
                        "double",
                        RemainingFields::v14,
                        value -> value.presentValue(number -> number.min(19d).finite())
                )
                .build();
        assertErrorsAt(
                validator.validate(new RemainingFields(false)),
                "#.integer [min]",
                "#.long [min]",
                "#.double [min]"
        );
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("remainingContainerOverloads")
    void givenWholeContainerAndOptionalPresenceOverloadsWhenTheyFailThenPreservesOverridesAndEmptyAttributes(
            String kind,
            int overload
    ) {
        if ("container".equals(kind)) {
            AtomicReference<Validator.ContainerValidatorBuilder<int[], Integer, Validator.NumericValidatorBuilder<Integer>>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).intArrayField("value", RemainingFields::v22, node::set);
            if (overload == 0) {
                assertSame(node.get(), node.get().notEmpty());
            } else if (overload == 1) {
                assertSame(node.get(), node.get().notEmpty("container.custom"));
            } else {
                assertSame(node.get(), node.get().notEmpty("container.custom", "\t \n"));
            }
            ValidationError error = assertSingleErrorAt(
                    node.get().build().validate(null),
                    "#",
                    overload == 0 ? "notEmpty" : "container.custom"
            );
            assertEmptyImmutableAttributes(error);
            if (overload == 2) {
                assertEquals("\t \n", error.getMessage());
            } else {
                assertNonblankMessage(error);
            }
        } else {
            AtomicReference<Validator.OptionalValidatorBuilder<OptionalInt, Integer, Validator.NumericValidatorBuilder<Integer>>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).optionalIntField("value", RemainingFields::v12, node::set);
            if (overload == 0) {
                assertSame(node.get(), node.get().isPresent());
            } else if (overload == 1) {
                assertSame(node.get(), node.get().isPresent("optional.custom"));
            } else {
                assertSame(node.get(), node.get().isPresent("optional.custom", "\t \n"));
            }
            Validator<OptionalInt> template = node.get().build();
            for (OptionalInt value : new OptionalInt[] { null, OptionalInt.empty() }) {
                ValidationError error = assertSingleErrorAt(
                        template.validate(value),
                        "#",
                        overload == 0 ? "isPresent" : "optional.custom"
                );
                assertEmptyImmutableAttributes(error);
                if (overload == 2) {
                    assertEquals("\t \n", error.getMessage());
                } else {
                    assertNonblankMessage(error);
                }
            }
        }
    }

    private static Stream<Arguments> remainingContainerOverloads() {
        return Stream.of("container", "optional")
                .flatMap(kind -> Stream.of(Arguments.of(kind, 0), Arguments.of(kind, 1), Arguments.of(kind, 2)));
    }

    private static Stream<String> remainingContainerCases() {
        return Stream.of(
                "iterableField",
                "arrayField",
                "mapField",
                "booleanArrayField",
                "charArrayField",
                "byteArrayField",
                "shortArrayField",
                "intArrayField",
                "longArrayField",
                "floatArrayField",
                "doubleArrayField"
        );
    }

    @Test
    void givenAContainerIteratorFailureAfterOneMemberWhenValidatingThenRetainsPriorErrorsAndContinuesOutsideRules() {
        Iterable<String> broken = () -> new Iterator<String>() {
            private int index;

            @Override
            public boolean hasNext() {
                return index < 2;
            }

            @Override
            public String next() {
                if (index++ == 0) {
                    return "a";
                }
                throw new IllegalStateException("Iterator failed");
            }
        };
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .iterableField(
                        "items",
                        input -> broken,
                        container -> container.validateEach(value -> value.rule("member.invalid", item -> false))
                )
                .rule("outside", value -> false)
                .build();
        List<ValidationError> errors = validator.validate(new RemainingFields(false));
        assertErrorsAt(errors, "#.items[0] [member.invalid]", "#.items [validation.executionFailed]", "# [outside]");
        ValidationError failure = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(failure, IllegalStateException.class, "Iterator failed");
    }

    @Test
    void givenNullMemberOrValueCallbacksWhenConfiguringThenRejectsThemAndStillAppliesSubsequentValidRules() {
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .intArrayField("items", RemainingFields::v22, array -> {
                    assertThrows(RuntimeException.class, () -> array.validateEach(null));
                    array.validateEach(value -> value.min(18));
                })
                .optionalIntField("value", RemainingFields::v12, optional -> {
                    assertThrows(RuntimeException.class, () -> optional.presentValue(null));
                    optional.presentValue(value -> value.min(19));
                })
                .build();
        assertErrorsAt(validator.validate(new RemainingFields(false)), "#.items[1] [min]", "#.value [min]");
    }

    @Test
    void givenEveryRemainingSelectorWhenInspectingPublicContractsThenKeepsSelectorsOnTheObjectFacadeAndOperationsOnCapabilities()
            throws NoSuchMethodException {
        for (Arguments args : (Iterable<Arguments>) remainingFieldCases()::iterator) {
            RemainingFieldCase<?> field = (RemainingFieldCase<?>) args.get()[0];
            Method selector = Validator.Builder.class
                    .getMethod(field.name, String.class, Function.class, Consumer.class);
            assertSame(Validator.FieldSelection.class, selector.getDeclaringClass());
            assertEquals(Validator.FieldSelection.class.getTypeParameters()[1], selector.getGenericReturnType());
            assertThrows(
                    NoSuchMethodException.class,
                    () -> Validator.NodeBuilder.class
                            .getMethod(field.name, String.class, Function.class, Consumer.class)
            );
            assertThrows(
                    NoSuchMethodException.class,
                    () -> Validator.AbstractNodeBuilder.class
                            .getMethod(field.name, String.class, Function.class, Consumer.class)
            );
        }
    }

    @Test
    void givenEveryRemainingPublicFacadeWhenCompilingThenPreservesConcreteValuesSelfTypesAndContainedBuilderTypes()
            throws IOException {
        String source = ALL_FIELD_POSITIVE_CLIENT;
        assertBuilderClientCompilation(
                source,
                true,
                "Every selector preserves its whole-value, self and contained-node types"
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRemainingFieldClients")
    void givenAnInvalidRemainingFieldClientWhenCompilingThenRejectsWrongBoundsContainedFacadesAndSelectorLeakage(
            String description,
            String source
    )
            throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> invalidRemainingFieldClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(
                cases,
                "Integer bounds cannot be Long",
                "Validator.builder(Person.class).intField(\"age\", value -> 18, age -> age.min(18L));"
        );
        addInvalidBuilderClient(
                cases,
                "Long bounds cannot be Integer",
                "Validator.builder(Person.class).longField(\"age\", value -> 18L, age -> age.min(18));"
        );
        addInvalidBuilderClient(
                cases,
                "Double bounds cannot be Float",
                "Validator.builder(Person.class).doubleField(\"age\", value -> 18d, age -> age.min(18f));"
        );
        addInvalidBuilderClient(
                cases,
                "Floating arrays preserve their scalar element facade",
                "Validator.builder(Person.class).doubleArrayField(\"items\", value -> new double[]{1}, items -> items.validateEach(item -> item.min(1f)));"
        );
        addInvalidBuilderClient(
                cases,
                "Character membership cannot contain Strings",
                "Validator.builder(Person.class).charField(\"letter\", value -> 'A', letter -> letter.oneOf(java.util.Collections.singletonList(\"A\")));"
        );
        addInvalidBuilderClient(
                cases,
                "Generic optional values remain object builders",
                "Validator.builder(Person.class).optionalField(\"value\", value -> java.util.Optional.of(\"x\"), optional -> optional.presentValue(text -> text.notEmpty()));"
        );
        addInvalidBuilderClient(
                cases,
                "Primitive optional bounds preserve Integer",
                "Validator.builder(Person.class).optionalIntField(\"value\", value -> java.util.OptionalInt.of(18), optional -> optional.presentValue(number -> number.min(18L)));"
        );
        addInvalidBuilderClient(
                cases,
                "Generic collection members do not become text builders",
                "Validator.builder(Person.class).iterableField(\"items\", value -> java.util.Arrays.asList(\"x\"), items -> items.validateEach(text -> text.notEmpty()));"
        );
        addInvalidBuilderClient(
                cases,
                "Map members are entries rather than values",
                "Validator.builder(Person.class).mapField(\"items\", value -> java.util.Collections.singletonMap(\"x\",\"y\"), map -> map.validateEach(entry -> entry.rule(value -> value.length()>0)));"
        );
        addInvalidBuilderClient(
                cases,
                "Temporal bounds retain their type",
                "Validator.builder(Person.class).localDateField(\"date\", value -> java.time.LocalDate.now(), date -> date.before(java.time.Instant.EPOCH));"
        );
        addInvalidBuilderClient(
                cases,
                "Node-only numeric facades do not gain selectors",
                "Validator.builder(Person.class).intField(\"age\", value -> 18, age -> age.min(0).stringField(\"text\", Object::toString, text -> {}));"
        );
        addInvalidBuilderClient(
                cases,
                "Optional whole-node callbacks receive the wrapper",
                "Validator.builder(Person.class).optionalIntField(\"age\", value -> java.util.OptionalInt.of(18), age -> age.min(0));"
        );
        addInvalidBuilderClient(
                cases,
                "Container whole-node callbacks receive the array",
                "Validator.builder(Person.class).intArrayField(\"items\", value -> new int[]{1}, array -> array.min(0));"
        );
        addInvalidBuilderClient(
                cases,
                "Floating facades have no decimal digit capability",
                "Validator.builder(Person.class).floatField(\"value\", value -> 1f, number -> number.digits(2,1));"
        );
        addInvalidBuilderClient(
                cases,
                "Container traversal is not a generic node operation",
                "Validator.builder(int[].class).validateEach(value -> value.notNull());"
        );
        return cases.stream();
    }

    private static Stream<Arguments> remainingFieldCases() {
        return Stream.of(
                Arguments.of(
                        fieldCase(
                                "charSequenceField",
                                "notEmpty",
                                RemainingFields::v0,
                                (parent, path, getter, common, constrained) -> parent.charSequenceField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "charField",
                                "isLetter",
                                RemainingFields::v1,
                                (parent, path, getter, common, constrained) -> parent.charField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.isLetter(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "intField",
                                "min",
                                RemainingFields::v2,
                                (parent, path, getter, common, constrained) -> parent.intField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(18),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "byteField",
                                "min",
                                RemainingFields::v3,
                                (parent, path, getter, common, constrained) -> parent.byteField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min((byte) 18),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "shortField",
                                "min",
                                RemainingFields::v4,
                                (parent, path, getter, common, constrained) -> parent.shortField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min((short) 18),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "longField",
                                "min",
                                RemainingFields::v5,
                                (parent, path, getter, common, constrained) -> parent.longField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(18L),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "bigIntegerField",
                                "min",
                                RemainingFields::v6,
                                (parent, path, getter, common, constrained) -> parent.bigIntegerField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(new BigInteger("18")),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "floatField",
                                "min",
                                RemainingFields::v7,
                                (parent, path, getter, common, constrained) -> parent.floatField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(18f),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "doubleField",
                                "min",
                                RemainingFields::v8,
                                (parent, path, getter, common, constrained) -> parent.doubleField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(18d),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "decimalField",
                                "min",
                                RemainingFields::v9,
                                (parent, path, getter, common, constrained) -> parent.decimalField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.min(new BigDecimal("18")),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "enumField",
                                "oneOf",
                                RemainingFields::v10,
                                (parent, path, getter, common, constrained) -> parent.enumField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value
                                                                .oneOf(Collections.singletonList(RemainingState.READY)),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "optionalField",
                                "isPresent",
                                RemainingFields::v11,
                                (parent, path, getter, common, constrained) -> parent.optionalField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.isPresent(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "optionalIntField",
                                "isPresent",
                                RemainingFields::v12,
                                (parent, path, getter, common, constrained) -> parent.optionalIntField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.isPresent(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "optionalLongField",
                                "isPresent",
                                RemainingFields::v13,
                                (parent, path, getter, common, constrained) -> parent.optionalLongField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.isPresent(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "optionalDoubleField",
                                "isPresent",
                                RemainingFields::v14,
                                (parent, path, getter, common, constrained) -> parent.optionalDoubleField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.isPresent(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "iterableField",
                                "notEmpty",
                                RemainingFields::v15,
                                (parent, path, getter, common, constrained) -> parent.iterableField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "arrayField",
                                "notEmpty",
                                RemainingFields::v16,
                                (parent, path, getter, common, constrained) -> parent.arrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "mapField",
                                "notEmpty",
                                RemainingFields::v17,
                                (parent, path, getter, common, constrained) -> parent.mapField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "booleanArrayField",
                                "notEmpty",
                                RemainingFields::v18,
                                (parent, path, getter, common, constrained) -> parent.booleanArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "charArrayField",
                                "notEmpty",
                                RemainingFields::v19,
                                (parent, path, getter, common, constrained) -> parent.charArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "byteArrayField",
                                "notEmpty",
                                RemainingFields::v20,
                                (parent, path, getter, common, constrained) -> parent.byteArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "shortArrayField",
                                "notEmpty",
                                RemainingFields::v21,
                                (parent, path, getter, common, constrained) -> parent.shortArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "intArrayField",
                                "notEmpty",
                                RemainingFields::v22,
                                (parent, path, getter, common, constrained) -> parent.intArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "longArrayField",
                                "notEmpty",
                                RemainingFields::v23,
                                (parent, path, getter, common, constrained) -> parent.longArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "floatArrayField",
                                "notEmpty",
                                RemainingFields::v24,
                                (parent, path, getter, common, constrained) -> parent.floatArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "doubleArrayField",
                                "notEmpty",
                                RemainingFields::v25,
                                (parent, path, getter, common, constrained) -> parent.doubleArrayField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.notEmpty(),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "instantField",
                                "before",
                                RemainingFields::v26,
                                (parent, path, getter, common, constrained) -> parent.instantField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.before(Instant.EPOCH.plusSeconds(1)),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "localDateField",
                                "before",
                                RemainingFields::v27,
                                (parent, path, getter, common, constrained) -> parent.localDateField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.before(LocalDate.of(2020, 1, 2)),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "localDateTimeField",
                                "before",
                                RemainingFields::v28,
                                (parent, path, getter, common, constrained) -> parent.localDateTimeField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.before(LocalDateTime.of(2020, 1, 2, 0, 0)),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "offsetDateTimeField",
                                "before",
                                RemainingFields::v29,
                                (parent, path, getter, common, constrained) -> parent.offsetDateTimeField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value
                                                                .before(OffsetDateTime.parse("2020-01-02T00:00Z")),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                ),
                Arguments.of(
                        fieldCase(
                                "zonedDateTimeField",
                                "before",
                                RemainingFields::v30,
                                (parent, path, getter, common, constrained) -> parent.zonedDateTimeField(
                                        path,
                                        getter,
                                        common == null ? null
                                                : child -> configureRemainingNode(
                                                        child,
                                                        value -> value.before(ZonedDateTime.parse("2020-01-02T00:00Z")),
                                                        common,
                                                        constrained
                                                )
                                )
                        )
                )
        );
    }

    private static final class RemainingFields {
        private final boolean absent;

        private boolean emptyContainers;

        private boolean emptyOptionals;

        private final AtomicInteger extractions = new AtomicInteger();

        private RuntimeException extractionFailure;

        private RemainingFields(boolean absent) {
            this.absent = absent;
        }

        private final StringBuilder data0 = new StringBuilder("x");

        private StringBuilder v0() {
            return absent ? null : data0;
        }

        private final Character data1 = Character.valueOf('A');

        private Character v1() {
            return absent ? null : data1;
        }

        private final Integer data2 = Integer.valueOf(18);

        private Integer v2() {
            return absent ? null : data2;
        }

        private final Byte data3 = Byte.valueOf((byte) 18);

        private Byte v3() {
            return absent ? null : data3;
        }

        private final Short data4 = Short.valueOf((short) 18);

        private Short v4() {
            return absent ? null : data4;
        }

        private final Long data5 = Long.valueOf(18L);

        private Long v5() {
            return absent ? null : data5;
        }

        private final BigInteger data6 = new BigInteger("18");

        private BigInteger v6() {
            return absent ? null : data6;
        }

        private final Float data7 = Float.valueOf(18f);

        private Float v7() {
            return absent ? null : data7;
        }

        private final Double data8 = Double.valueOf(18d);

        private Double v8() {
            return absent ? null : data8;
        }

        private final BigDecimal data9 = new BigDecimal("18.00");

        private BigDecimal v9() {
            return absent ? null : data9;
        }

        private final RemainingState data10 = RemainingState.READY;

        private RemainingState v10() {
            return absent ? null : data10;
        }

        private final Optional<String> data11 = Optional.of("x");

        private Optional<String> v11() {
            return absent ? null : emptyOptionals ? Optional.empty() : data11;
        }

        private final OptionalInt data12 = OptionalInt.of(18);

        private OptionalInt v12() {
            return absent ? null : emptyOptionals ? OptionalInt.empty() : data12;
        }

        private final OptionalLong data13 = OptionalLong.of(18L);

        private OptionalLong v13() {
            return absent ? null : emptyOptionals ? OptionalLong.empty() : data13;
        }

        private final OptionalDouble data14 = OptionalDouble.of(18d);

        private OptionalDouble v14() {
            return absent ? null : emptyOptionals ? OptionalDouble.empty() : data14;
        }

        private final List<String> data15 = new ArrayList<>(Arrays.asList("a", null));

        private List<String> v15() {
            return absent ? null : emptyContainers ? Collections.emptyList() : data15;
        }

        private final String[] data16 = new String[] { "a", null };

        private String[] v16() {
            return absent ? null : emptyContainers ? new String[0] : data16;
        }

        private final LinkedHashMap<UnprintableKey, String> data17 = remainingMap();

        private LinkedHashMap<UnprintableKey, String> v17() {
            return absent ? null : emptyContainers ? new LinkedHashMap<>() : data17;
        }

        private final boolean[] data18 = new boolean[] { true, false };

        private boolean[] v18() {
            return absent ? null : emptyContainers ? new boolean[0] : data18;
        }

        private final char[] data19 = new char[] { 'A', '7' };

        private char[] v19() {
            return absent ? null : emptyContainers ? new char[0] : data19;
        }

        private final byte[] data20 = new byte[] { 18, 1 };

        private byte[] v20() {
            return absent ? null : emptyContainers ? new byte[0] : data20;
        }

        private final short[] data21 = new short[] { 18, 1 };

        private short[] v21() {
            return absent ? null : emptyContainers ? new short[0] : data21;
        }

        private final int[] data22 = new int[] { 18, 1 };

        private int[] v22() {
            return absent ? null : emptyContainers ? new int[0] : data22;
        }

        private final long[] data23 = new long[] { 18L, 1L };

        private long[] v23() {
            return absent ? null : emptyContainers ? new long[0] : data23;
        }

        private final float[] data24 = new float[] { 18f, 1f };

        private float[] v24() {
            return absent ? null : emptyContainers ? new float[0] : data24;
        }

        private final double[] data25 = new double[] { 18d, 1d };

        private double[] v25() {
            return absent ? null : emptyContainers ? new double[0] : data25;
        }

        private final Instant data26 = Instant.EPOCH;

        private Instant v26() {
            return absent ? null : data26;
        }

        private final LocalDate data27 = LocalDate.of(2020, 1, 1);

        private LocalDate v27() {
            return absent ? null : data27;
        }

        private final LocalDateTime data28 = LocalDateTime.of(2020, 1, 1, 0, 0);

        private LocalDateTime v28() {
            return absent ? null : data28;
        }

        private final OffsetDateTime data29 = OffsetDateTime.parse("2020-01-01T00:00Z");

        private OffsetDateTime v29() {
            return absent ? null : data29;
        }

        private final ZonedDateTime data30 = ZonedDateTime.parse("2020-01-01T00:00Z");

        private ZonedDateTime v30() {
            return absent ? null : data30;
        }
    }

    private static Stream<Arguments> remainingNumericMinCases() {
        List<NumericMinCase<?>> cases = new ArrayList<>();
        cases.add(new NumericMinCase<Integer>("Integer", 18, Arrays.asList(null, 17, 18, 19), () -> {
            AtomicReference<Validator.NumericRules<Integer, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).intField("value", RemainingFields::v2, node::set);
            return node.get();
        }));
        cases.add(
                new NumericMinCase<Byte>(
                        "Byte", (byte) 18, Arrays.asList(null, (byte) 17, (byte) 18, (byte) 19), () -> {
                            AtomicReference<Validator.NumericRules<Byte, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class).byteField("value", RemainingFields::v3, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new NumericMinCase<Short>(
                        "Short", (short) 18, Arrays.asList(null, (short) 17, (short) 18, (short) 19), () -> {
                            AtomicReference<Validator.NumericRules<Short, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .shortField("value", RemainingFields::v4, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new NumericMinCase<Long>(
                        "Long", 9007199254740993L,
                        Arrays.asList(null, 9007199254740992L, 9007199254740993L, 9007199254740994L), () -> {
                            AtomicReference<Validator.NumericRules<Long, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class).longField("value", RemainingFields::v5, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new NumericMinCase<BigInteger>(
                        "BigInteger", new BigInteger("100000000000000000000000000000000000001"),
                        Arrays.asList(
                                null,
                                new BigInteger("100000000000000000000000000000000000000"),
                                new BigInteger("100000000000000000000000000000000000001"),
                                new BigInteger("100000000000000000000000000000000000002")
                        ), () -> {
                            AtomicReference<Validator.NumericRules<BigInteger, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .bigIntegerField("value", RemainingFields::v6, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(new NumericMinCase<Float>("Float", 18f, Arrays.asList(null, 17f, 18f, 19f), () -> {
            AtomicReference<Validator.NumericRules<Float, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).floatField("value", RemainingFields::v7, node::set);
            return node.get();
        }));
        cases.add(new NumericMinCase<Double>("Double", 18d, Arrays.asList(null, 17d, 18d, 19d), () -> {
            AtomicReference<Validator.NumericRules<Double, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).doubleField("value", RemainingFields::v8, node::set);
            return node.get();
        }));
        cases.add(
                new NumericMinCase<BigDecimal>(
                        "BigDecimal", new BigDecimal("18.00"),
                        Arrays.asList(
                                null,
                                new BigDecimal("17.999999999999999999999999999999"),
                                new BigDecimal("18.0"),
                                new BigDecimal("18.000000000000000000000000000001")
                        ), () -> {
                            AtomicReference<Validator.NumericRules<BigDecimal, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .decimalField("value", RemainingFields::v9, node::set);
                            return node.get();
                        }
                )
        );
        return cases.stream()
                .flatMap(test -> Stream.of(Arguments.of(test, 0), Arguments.of(test, 1), Arguments.of(test, 2)));
    }

    private static Stream<Arguments> remainingBeforeCases() {
        List<TemporalBeforeCase<?>> cases = new ArrayList<>();
        cases.add(
                new TemporalBeforeCase<Instant>(
                        "Instant", Instant.EPOCH,
                        Arrays.asList(null, Instant.EPOCH.minusSeconds(1), Instant.EPOCH, Instant.EPOCH.plusSeconds(1)),
                        () -> {
                            AtomicReference<Validator.TemporalRules<Instant, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .instantField("value", RemainingFields::v26, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new TemporalBeforeCase<LocalDate>(
                        "LocalDate", LocalDate.of(2020, 1, 2),
                        Arrays.asList(
                                null,
                                LocalDate.of(2020, 1, 1),
                                LocalDate.of(2020, 1, 2),
                                LocalDate.of(2020, 1, 3)
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<LocalDate, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .localDateField("value", RemainingFields::v27, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new TemporalBeforeCase<LocalDateTime>(
                        "LocalDateTime", LocalDateTime.of(2020, 1, 2, 0, 0),
                        Arrays.asList(
                                null,
                                LocalDateTime.of(2020, 1, 1, 0, 0),
                                LocalDateTime.of(2020, 1, 2, 0, 0),
                                LocalDateTime.of(2020, 1, 3, 0, 0)
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<LocalDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .localDateTimeField("value", RemainingFields::v28, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new TemporalBeforeCase<OffsetDateTime>(
                        "OffsetDateTime", OffsetDateTime.parse("2020-01-01T00:00Z"),
                        Arrays.asList(
                                null,
                                OffsetDateTime.parse("2020-01-01T05:00+06:00"),
                                OffsetDateTime.parse("2020-01-01T06:00+06:00"),
                                OffsetDateTime.parse("2020-01-01T07:00+06:00")
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<OffsetDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .offsetDateTimeField("value", RemainingFields::v29, node::set);
                            return node.get();
                        }
                )
        );
        cases.add(
                new TemporalBeforeCase<ZonedDateTime>(
                        "ZonedDateTime", ZonedDateTime.parse("2020-01-01T00:00Z"),
                        Arrays.asList(
                                null,
                                ZonedDateTime.parse("2020-01-01T05:00+06:00"),
                                ZonedDateTime.parse("2020-01-01T06:00+06:00"),
                                ZonedDateTime.parse("2020-01-01T07:00+06:00")
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<ZonedDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .zonedDateTimeField("value", RemainingFields::v30, node::set);
                            return node.get();
                        }
                )
        );
        return cases.stream()
                .flatMap(test -> Stream.of(Arguments.of(test, 0), Arguments.of(test, 1), Arguments.of(test, 2)));
    }

    private static void selectRemainingMembers(
            Validator.Builder<RemainingFields> parent,
            String kind,
            Consumer<Validator.NodeBuilder<?, ?>> member
    ) {
        switch (kind) {
            case "iterableField":
                parent.iterableField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v15();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "arrayField":
                parent.arrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v16();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "mapField":
                parent.mapField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v17();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "booleanArrayField":
                parent.booleanArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v18();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "charArrayField":
                parent.charArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v19();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "byteArrayField":
                parent.byteArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v20();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "shortArrayField":
                parent.shortArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v21();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "intArrayField":
                parent.intArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v22();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "longArrayField":
                parent.longArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v23();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "floatArrayField":
                parent.floatArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v24();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            case "doubleArrayField":
                parent.doubleArrayField("items", input -> {
                    input.extractions.incrementAndGet();
                    return input.v25();
                },
                        container -> container
                                .onlyIf(value -> true, scoped -> scoped.validateEach(child -> member.accept(child)))
                );
                break;
            default:
                throw new AssertionError(kind);
        }
    }

    private static void selectRemainingOptional(
            Validator.Builder<RemainingFields> parent,
            String kind,
            Consumer<Validator.NodeBuilder<?, ?>> member
    ) {
        switch (kind) {
            case "optionalField":
                parent.optionalField(
                        "optional",
                        RemainingFields::v11,
                        optional -> optional.isPresent()
                                .onlyIf(value -> true, scoped -> scoped.presentValue(child -> member.accept(child)))
                );
                break;
            case "optionalIntField":
                parent.optionalIntField(
                        "optional",
                        RemainingFields::v12,
                        optional -> optional.isPresent()
                                .onlyIf(value -> true, scoped -> scoped.presentValue(child -> member.accept(child)))
                );
                break;
            case "optionalLongField":
                parent.optionalLongField(
                        "optional",
                        RemainingFields::v13,
                        optional -> optional.isPresent()
                                .onlyIf(value -> true, scoped -> scoped.presentValue(child -> member.accept(child)))
                );
                break;
            case "optionalDoubleField":
                parent.optionalDoubleField(
                        "optional",
                        RemainingFields::v14,
                        optional -> optional.isPresent()
                                .onlyIf(value -> true, scoped -> scoped.presentValue(child -> member.accept(child)))
                );
                break;
            default:
                throw new AssertionError(kind);
        }
    }
    // P002: build().

    @Test
    void givenBuilderChangesAfterBuildWhenValidatingThenEarlierValidatorKeepsOriginalRules() {
        Validator.Builder<Person> builder = Validator.builder(Person.class);
        builder.rule(person -> false);
        Validator<Person> first = builder.build();

        builder.rule(person -> false);
        Validator<Person> second = builder.build();

        List<ValidationError> firstErrors = first.validate(new Person());
        List<ValidationError> secondErrors = second.validate(new Person());
        assertEquals(1, firstErrors.size());
        assertEquals(2, secondErrors.size());
    }

    // P003: validate(T). Field traversal checks are in the P014 section below.

    @Test
    void givenPassingAndFailingRulesWhenValidatingThenCollectsEveryApplicableFailureAtRoot() {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("first", "First rule failed", person -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .rule("passing", "Passing rule", person -> {
                    evaluations.incrementAndGet();
                    return true;
                })
                .rule("last", "Last rule failed", person -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertEquals(3, evaluations.get());
        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().anyMatch(error -> "first".equals(error.getCode())));
        assertTrue(errors.stream().anyMatch(error -> "last".equals(error.getCode())));
    }

    @Test
    void givenRepeatedInputsWhenValidatingThenReturnsIndependentImmutableErrorLists() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("name.required", "Name is required", person -> person.name != null)
                .build();

        List<ValidationError> first = validator.validate(new Person());
        Person namedPerson = new Person();
        namedPerson.name = "Ada";
        List<ValidationError> second = validator.validate(namedPerson);
        List<ValidationError> third = validator.validate(new Person());

        assertNotSame(first, second);
        assertNotSame(first, third);
        assertSingleError(first, "name.required", "Name is required");
        assertTrue(second.isEmpty());
        assertSingleError(third, "name.required", "Name is required");
        ValidationError replacement = new ValidationError("#", "age.required", "Age is required");
        assertThrows(UnsupportedOperationException.class, () -> first.add(replacement));
        assertThrows(UnsupportedOperationException.class, () -> first.set(0, replacement));
        assertThrows(UnsupportedOperationException.class, () -> first.remove(0));
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, () -> second.add(replacement));
    }

    @Test
    void givenSharedIncludedValidatorsWhenValidatingConcurrentlyThenKeepsRootAndNestedResultsIsolatedAndImmutable()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                null,
                new Person(null),
                new Person(new Address(null)),
                new Person(new Address("Main Street"))
        );
        String[][] expectedErrors = {
                { "# [notNull]", "#.address [validation.skipped]" },
                { "#.address [notNull]", "#.address.streetName [validation.skipped]" },
                { "#.address.streetName [notNull]" },
                {}
        };
        CyclicBarrier validationBarrier = new CyclicBarrier(inputs.size());
        Validator<Address> sharedAddress = Validator.builder(Address.class)
                .notNull()
                .field("streetName", Address::getStreetName, street -> street.notNull())
                .build();
        Validator<Person> sharedPerson = Validator.builder(Person.class)
                .notNull()
                .field("address", Person::getAddress, address -> address.include(sharedAddress))
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    awaitConcurrentValidation(validationBarrier);
                    return true;
                })
                .include(sharedPerson)
                .rule(person -> {
                    awaitConcurrentValidation(validationBarrier);
                    return true;
                })
                .build();

        assertConcurrentResults(validator, inputs, expectedErrors);
    }

    @Test
    void givenNoRulesWhenValidatingNullRootThenReturnsImmutableEmptyErrorList() {
        Validator<Person> validator = Validator.builder(Person.class).build();

        List<ValidationError> errors = validator.validate(null);

        assertTrue(errors.isEmpty());
        assertThrows(
                UnsupportedOperationException.class,
                () -> errors.add(new ValidationError("#", "person.required", "Person is required"))
        );
    }

    @Test
    void givenNullRootWhenRulesAreNullAwareThenReportsOnlyUnsatisfiedRuleAtRoot() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("person.required", "Person is required", Objects::nonNull)
                .rule("person.absent", "Person must be absent", Objects::isNull)
                .build();

        assertSingleError(validator.validate(null), "person.required", "Person is required");
    }

    @Test
    void givenPredicateThrowsRuntimeExceptionWhenValidatingThenRecordsFailureAndContinuesIndependentRules() {
        AtomicInteger independentRuleEvaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("name.required", "Name is required", person -> {
                    throw new IllegalStateException("broken predicate");
                })
                .rule("age.invalid", "Age is invalid", person -> {
                    independentRuleEvaluations.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertEquals(1, independentRuleEvaluations.get());
        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing execution failure"));
        assertTrue(executionError.getMessage().contains(IllegalStateException.class.getName()));
        assertTrue(executionError.getMessage().contains("broken predicate"));
        assertTrue(errors.stream().anyMatch(error -> "age.invalid".equals(error.getCode())));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "broken predicate" })
    void givenAnonymousPredicateExceptionWhenValidatingThenReportsBinaryClassNameAtRootAndContinuesIndependentRules(
            String message
    ) {
        RuntimeException failure = new RuntimeException(message) {
            private static final long serialVersionUID = 1L;
        };
        AtomicInteger independentRules = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    throw failure;
                })
                .rule("person.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(new Person()));

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [person.invalid]");
        assertEquals(1, independentRules.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing execution failure"));
        assertExceptionDetails(executionError, failure.getClass(), message);
    }

    @Test
    void givenPredicateExceptionWithThrowingMessageWhenValidatingThenRecordsFailureAndContinuesIndependentRules() {
        AtomicInteger independentRuleEvaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    throw new ThrowingMessageException();
                })
                .rule("independent.invalid", person -> {
                    independentRuleEvaluations.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(new Person()));

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [independent.invalid]");
        assertEquals(1, independentRuleEvaluations.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing execution failure"));
        assertNonblankMessage(executionError);
        assertTrue(executionError.getMessage().contains(ThrowingMessageException.class.getName()));
    }

    @Test
    void givenNullRootWhenPredicateDereferencesItThenRecordsExecutionFailureAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("name.required", "Name is required", person -> person.name != null)
                .build()
                .validate(null);

        assertSingleErrorWithCode(errors, "validation.executionFailed");
        assertTrue(errors.get(0).getMessage().contains(NullPointerException.class.getName()));
    }

    @Test
    void givenPredicateThrowsWithoutMessageWhenValidatingThenRecordsExceptionClassAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule(person -> {
                    throw new IllegalStateException();
                })
                .build()
                .validate(new Person());

        assertSingleErrorWithCode(errors, "validation.executionFailed");
        assertTrue(errors.get(0).getMessage().contains(IllegalStateException.class.getName()));
    }

    @Test
    void givenTwoThrowingPredicatesWhenValidatingThenCollectsBothExecutionFailuresAtRoot() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    throw new IllegalStateException("first failure");
                })
                .rule(person -> {
                    throw new IllegalArgumentException("second failure");
                })
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().allMatch(error -> "validation.executionFailed".equals(error.getCode())));
        assertTrue(errors.stream().anyMatch(error -> error.getMessage().contains("first failure")));
        assertTrue(errors.stream().anyMatch(error -> error.getMessage().contains("second failure")));
    }

    @Test
    void givenPredicateThrowsJvmErrorWhenValidatingThenPropagatesSameError() {
        AssertionError failure = new AssertionError("fatal failure");
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    throw failure;
                })
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(new Person())));
    }

    // P005: notNull().

    @Test
    void givenNullRootWhenRootNotNullUsesDefaultsThenReportsNotNullCodeAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .notNull()
                .build()
                .validate(null);

        assertSingleErrorWithCode(errors, "notNull");
        assertNonblankMessage(errors.get(0));
    }

    @Test
    void givenNonNullRootWhenRootNotNullUsesDefaultsThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class).notNull().build();

        assertTrue(validator.validate(new Person()).isEmpty());
    }

    @Test
    void givenNullRootAndAnotherFailingRuleWhenUsingDefaultRootNotNullThenCollectsBothErrorsAtRoot() {
        Validator<Person> validator = Validator.builder(Person.class)
                .notNull()
                .rule("person.invalid", "Person is invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().anyMatch(error -> "notNull".equals(error.getCode())));
        assertTrue(errors.stream().anyMatch(error -> "person.invalid".equals(error.getCode())));
    }

    // P006: notNull(code).

    @Test
    void givenNullRootWhenRootNotNullHasCustomCodeThenReportsCodeAndDefaultMessageAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .notNull("person.required")
                .build()
                .validate(null);
        List<ValidationError> defaultErrors = Validator.builder(Person.class).notNull().build().validate(null);

        assertSingleErrorWithCode(errors, "person.required");
        assertNonblankMessage(errors.get(0));
        assertEquals(defaultErrors.get(0).getMessage(), errors.get(0).getMessage());
    }

    @Test
    void givenNonNullRootWhenRootNotNullHasCustomCodeThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class).notNull("person.required").build();

        assertTrue(validator.validate(new Person()).isEmpty());
    }

    @Test
    void givenNullRootAndIndependentFailingRuleWhenUsingCustomNotNullCodeThenCollectsBothErrorsAtRoot() {
        Validator<Person> validator = Validator.builder(Person.class)
                .notNull("person.required")
                .rule(person -> false)
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().anyMatch(error -> "person.required".equals(error.getCode())));
        assertTrue(errors.stream().anyMatch(error -> "rule.unsatisfied".equals(error.getCode())));
    }

    @Test
    void givenNullOrBlankCodeWhenAddingRootNotNullWithCodeThenRejectsConfiguration() {
        for (String code : new String[] { null, "", "   ", "\t\r\n" }) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class).notNull(code).build()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "\u2003", "\u3000", "\t \u2003\u3000\r\n" })
    void givenUnicodeWhitespaceOnlyCodeWhenAddingRootNotNullWithCodeThenRejectsConfiguration(String code) {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).notNull(code).build()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { " person.required ", "\u2003person.required\u3000", "person required" })
    void givenNonblankCodeContainingWhitespaceWhenAddingRootNotNullWithCodeThenPreservesExplicitCode(String code) {
        Validator<Person> validator = assertDoesNotThrow(
                () -> Validator.builder(Person.class).notNull(code).build()
        );

        assertSingleErrorWithCode(validator.validate(null), code);
    }

    // P007: notNull(code, message). Attributes are introduced in P011.

    @Test
    void givenNullRootWhenRootNotNullHasOverridesThenReportsCustomMetadataAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .notNull("person.required", "Person is required")
                .build()
                .validate(null);

        assertSingleError(errors, "person.required", "Person is required");
    }

    @Test
    void givenNonNullRootWhenRootNotNullHasOverridesThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class)
                .notNull("person.required", "Person is required")
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
    }

    @Test
    void givenNullRootAndIndependentFailingRuleWhenUsingNotNullOverridesThenCollectsBothErrorsAtRoot() {
        Validator<Person> validator = Validator.builder(Person.class)
                .notNull("person.required", "Person is required")
                .rule("name.required", "Name is required", person -> person != null)
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().anyMatch(error -> "person.required".equals(error.getCode())));
        assertTrue(errors.stream().anyMatch(error -> "name.required".equals(error.getCode())));
    }

    @Test
    void givenNullOrBlankCodeWhenAddingRootNotNullWithOverridesThenRejectsConfiguration() {
        for (String code : new String[] { null, "", "   ", "\t\r\n" }) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class).notNull(code, "Person is required").build()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "\u2003", "\u3000", "\t \u2003\u3000\r\n" })
    void givenUnicodeWhitespaceOnlyCodeWhenAddingRootNotNullWithOverridesThenRejectsConfiguration(String code) {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).notNull(code, "Person is required").build()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { " person.required ", "\u2003person.required\u3000", "person required" })
    void givenNonblankCodeContainingWhitespaceWhenAddingRootNotNullWithOverridesThenPreservesExplicitMetadata(
            String code
    ) {
        Validator<Person> validator = assertDoesNotThrow(
                () -> Validator.builder(Person.class).notNull(code, "Person is required").build()
        );

        assertSingleError(validator.validate(null), code, "Person is required");
    }

    @Test
    void givenNullMessageWhenAddingRootNotNullWithOverridesThenRejectsConfiguration() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).notNull("person.required", null).build()
        );
    }

    @Test
    void givenBlankMessageWhenAddingRootNotNullWithOverridesThenPreservesExplicitMessage() {
        for (String message : new String[] { "", "   " }) {
            List<ValidationError> errors = Validator.builder(Person.class)
                    .notNull("person.required", message)
                    .build()
                    .validate(null);

            assertSingleError(errors, "person.required", message);
        }
    }

    // P008: rule(predicate).

    @Test
    void givenPredicateOnlyRuleWhenPredicateFailsThenReportsDefaultMetadataAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule(person -> person.name != null)
                .build()
                .validate(new Person());

        assertSingleErrorWithCode(errors, "rule.unsatisfied");
        assertNonblankMessage(errors.get(0));
    }

    @Test
    void givenPredicateOnlyRuleWhenPredicatePassesThenReportsNoErrors() {
        Person person = new Person();
        person.name = "Ada";
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(value -> value.name != null)
                .build();

        assertTrue(validator.validate(person).isEmpty());
    }

    @Test
    void givenNullRootWhenPredicateOnlyRuleReturnsFalseThenReportsOrdinaryFailureAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule(Objects::nonNull)
                .build()
                .validate(null);

        assertSingleErrorWithCode(errors, "rule.unsatisfied");
    }

    @Test
    void givenNullRootWhenPredicateOnlyRuleReturnsTrueThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class).rule(Objects::isNull).build();

        assertTrue(validator.validate(null).isEmpty());
    }

    @Test
    void givenNullRootWhenPredicateOnlyRuleDereferencesItThenReportsExecutionFailureAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule(value -> value.name != null)
                .build()
                .validate(null);

        assertSingleErrorWithCode(errors, "validation.executionFailed");
        assertTrue(errors.get(0).getMessage().contains(NullPointerException.class.getName()));
    }

    @Test
    void givenTwoFailingPredicateOnlyRulesWhenValidatingThenReportsBothAtRootWithoutDeduplication() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(value -> false)
                .rule(value -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(error -> "#".equals(error.getPath())));
        assertTrue(errors.stream().allMatch(error -> "rule.unsatisfied".equals(error.getCode())));
    }

    @Test
    void givenSupertypePredicateWhenAddingPredicateOnlyRuleThenValidatesSubtypeAtCurrentNode() {
        Predicate<Object> present = Objects::nonNull;
        Validator<String> validator = Validator.builder(String.class).rule(present).build();

        assertTrue(validator.validate("Ada").isEmpty());
        assertSingleErrorWithCode(validator.validate(null), "rule.unsatisfied");
    }

    @Test
    void givenNullPredicateWhenAddingPredicateOnlyRuleThenRejectsConfiguration() {
        assertThrows(RuntimeException.class, () -> Validator.builder(Person.class).rule(null).build());
    }

    // P009: rule(code, predicate). The string supplies metadata, never a path.

    @Test
    void givenCustomCodeWhenTwoArgumentRuleFailsThenReportsCodeAndDefaultMessageAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("name.required", person -> person.name != null)
                .build()
                .validate(new Person());
        List<ValidationError> defaultErrors = Validator.builder(Person.class)
                .rule(person -> false)
                .build()
                .validate(new Person());

        assertSingleErrorWithCode(errors, "name.required");
        assertNonblankMessage(errors.get(0));
        assertEquals(defaultErrors.get(0).getMessage(), errors.get(0).getMessage());
    }

    @Test
    void givenPassingTwoArgumentRuleWhenValidatingThenReportsNoErrors() {
        Person person = new Person();
        person.name = "Ada";
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("name.required", value -> value.name != null)
                .build();

        assertTrue(validator.validate(person).isEmpty());
    }

    @Test
    void givenNullRootWhenTwoArgumentRuleReturnsFalseThenReportsCustomCodeAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("person.required", Objects::nonNull)
                .build()
                .validate(null);

        assertSingleErrorWithCode(errors, "person.required");
        assertNonblankMessage(errors.get(0));
    }

    @Test
    void givenNullRootWhenTwoArgumentRuleReturnsTrueThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class).rule("person.absent", Objects::isNull).build();

        assertTrue(validator.validate(null).isEmpty());
    }

    @Test
    void givenThrowingTwoArgumentRuleWhenValidatingThenReportsExecutionFailureAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("name.required", value -> {
                    throw new IllegalStateException("lookup failed");
                })
                .build()
                .validate(new Person());

        assertSingleErrorWithCode(errors, "validation.executionFailed");
        assertTrue(errors.get(0).getMessage().contains(IllegalStateException.class.getName()));
        assertTrue(errors.get(0).getMessage().contains("lookup failed"));
    }

    @Test
    void givenNullOrBlankCodeWhenAddingTwoArgumentRuleThenRejectsConfiguration() {
        for (String code : new String[] { null, "", "   ", "\t\r\n" }) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class).rule(code, person -> true).build()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "\u2003", "\u3000", "\t \u2003\u3000\r\n" })
    void givenUnicodeWhitespaceOnlyCodeWhenAddingTwoArgumentRuleThenRejectsConfiguration(String code) {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).rule(code, person -> true).build()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { " person.required ", "\u2003person.required\u3000", "person required" })
    void givenNonblankCodeContainingWhitespaceWhenAddingTwoArgumentRuleThenPreservesExplicitCode(String code) {
        Validator<Person> validator = assertDoesNotThrow(
                () -> Validator.builder(Person.class).rule(code, person -> false).build()
        );

        assertSingleErrorWithCode(validator.validate(new Person()), code);
    }

    @Test
    void givenSupertypePredicateWhenAddingCodeOnlyRuleThenPreservesCodeAndValidatesSubtype() {
        Predicate<CharSequence> nonEmpty = value -> value != null && value.length() > 0;
        Validator<String> validator = Validator.builder(String.class).rule("text.required", nonEmpty).build();

        assertTrue(validator.validate("Ada").isEmpty());
        List<ValidationError> errors = validator.validate("");
        assertSingleErrorWithCode(errors, "text.required");
        assertNonblankMessage(errors.get(0));
    }

    @Test
    void givenNullPredicateWhenAddingTwoArgumentRuleThenRejectsConfiguration() {
        assertThrows(RuntimeException.class, () -> Validator.builder(Person.class).rule("name.required", null).build());
    }

    // P010: rule(code, message, predicate), replacing the retired P004 overload.

    @Test
    void givenCodeAndMessageWhenThreeArgumentRuleFailsThenReportsBothAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("name.required", "Name is required", person -> person.name != null)
                .build()
                .validate(new Person());

        assertSingleError(errors, "name.required", "Name is required");
    }

    @Test
    void givenSupertypePredicateWhenAddingCodeAndMessageRuleThenPreservesMetadataAtCurrentNode() {
        Predicate<Object> present = Objects::nonNull;
        Validator<String> validator = Validator.builder(String.class)
                .rule("text.required", "Text is required", present)
                .build();

        assertTrue(validator.validate("Ada").isEmpty());
        assertSingleError(validator.validate(null), "text.required", "Text is required");
    }

    @Test
    void givenPassingThreeArgumentRuleWhenValidatingThenReportsNoErrors() {
        Person person = new Person();
        person.name = "Ada";
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("name.required", "Name is required", value -> value.name != null)
                .build();

        assertTrue(validator.validate(person).isEmpty());
    }

    @Test
    void givenNullRootWhenThreeArgumentRuleReturnsFalseThenReportsCustomMetadataAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("person.required", "Person is required", Objects::nonNull)
                .build()
                .validate(null);

        assertSingleError(errors, "person.required", "Person is required");
    }

    @Test
    void givenNullRootWhenThreeArgumentRuleReturnsTrueThenReportsNoErrors() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("person.absent", "Person must be absent", Objects::isNull)
                .build();

        assertTrue(validator.validate(null).isEmpty());
    }

    @Test
    void givenThrowingThreeArgumentRuleWhenValidatingThenReportsExecutionFailureAtRoot() {
        List<ValidationError> errors = Validator.builder(Person.class)
                .rule("name.required", "Name is required", value -> {
                    throw new IllegalStateException("lookup failed");
                })
                .build()
                .validate(new Person());

        assertSingleErrorWithCode(errors, "validation.executionFailed");
        assertTrue(errors.get(0).getMessage().contains(IllegalStateException.class.getName()));
        assertTrue(errors.get(0).getMessage().contains("lookup failed"));
    }

    @Test
    void givenNullOrBlankCodeWhenAddingThreeArgumentRuleThenRejectsConfiguration() {
        for (String code : new String[] { null, "", "   ", "\t\r\n" }) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class).rule(code, "Name is required", person -> true).build()
            );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "\u2003", "\u3000", "\t \u2003\u3000\r\n" })
    void givenUnicodeWhitespaceOnlyCodeWhenAddingThreeArgumentRuleThenRejectsConfiguration(String code) {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).rule(code, "Name is required", person -> true).build()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { " person.required ", "\u2003person.required\u3000", "person required" })
    void givenNonblankCodeContainingWhitespaceWhenAddingThreeArgumentRuleThenPreservesExplicitMetadata(String code) {
        Validator<Person> validator = assertDoesNotThrow(
                () -> Validator.builder(Person.class).rule(code, "Person is required", person -> false).build()
        );

        assertSingleError(validator.validate(new Person()), code, "Person is required");
    }

    @Test
    void givenNullMessageWhenAddingThreeArgumentRuleThenRejectsConfiguration() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).rule("name.required", null, person -> true).build()
        );
    }

    @Test
    void givenBlankMessageWhenAddingThreeArgumentRuleThenPreservesExplicitMessage() {
        for (String message : new String[] { "", "   " }) {
            Validator<Person> validator = assertDoesNotThrow(
                    () -> Validator.builder(Person.class).rule("name.required", message, person -> false).build()
            );

            assertSingleError(validator.validate(new Person()), "name.required", message);
        }
    }

    @Test
    void givenNullPredicateWhenAddingThreeArgumentRuleThenRejectsConfiguration() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).rule("name.required", "Name is required", null).build()
        );
    }

    @Test
    void givenRevisedRuleApiWhenInspectingPublicMethodsThenPathTakingFourArgumentOverloadIsAbsent() {
        assertThrows(
                NoSuchMethodException.class,
                () -> Validator.Builder.class
                        .getMethod("rule", String.class, String.class, String.class, Predicate.class)
        );
    }

    // P011: ValidationError.getAttributes() and the attributes constructor.
    // Producer-specific attributes and nested diagnostic snapshots are covered
    // when their APIs are introduced.

    @Test
    void whenInspectingAttributesAccessorThenFindsAPublicNoArgumentMethodReturningAMap() throws NoSuchMethodException {
        assertEquals(Map.class, ValidationError.class.getMethod("getAttributes").getReturnType());
    }

    @ParameterizedTest
    @ValueSource(strings = { "#", "#.address", "#.lines[0].sku", "#.contacts[1].value.number" })
    void givenErrorCreatedWithoutAttributesWhenReadingAttributesThenReturnsAnEmptyImmutableMapAndPreservesMetadata(
            String path
    ) {
        ValidationError error = new ValidationError(path, "value.invalid", "Value is invalid");

        assertEmptyImmutableAttributes(error);

        assertAll(
                () -> assertEquals(path, error.getPath()),
                () -> assertEquals("value.invalid", error.getCode()),
                () -> assertEquals("Value is invalid", error.getMessage())
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenMutableAttributesWhenTheSourceChangesAfterConstructionThenErrorRetainsItsOriginalSnapshot(
            boolean initiallyEmpty
    ) {
        Map<String, Object> source = new HashMap<>();
        if (!initiallyEmpty) {
            source.put("min", 18);
        }
        Map<String, Object> expected = new HashMap<>(source);
        ValidationError error = new ValidationError("#.age", "age.invalid", "Age is invalid", source);

        source.put("min", 21);
        source.put("max", 120);

        Map<String, Object> attributes = error.getAttributes();
        assertEquals(expected, attributes);
        source.clear();
        assertEquals(expected, attributes);
        assertEquals(expected, error.getAttributes());
        assertImmutableAttributes(error);
    }

    @Test
    void givenUnmodifiableAttributesViewWhenItsBackingMapChangesThenErrorRetainsTheValuesAtConstruction() {
        Map<String, Object> source = new HashMap<>();
        source.put("min", 18);
        Map<String, Object> view = Collections.unmodifiableMap(source);
        ValidationError error = new ValidationError("#.age", "min", "Age must be at least 18", view);

        source.put("min", 21);

        assertEquals(Collections.singletonMap("min", 18), error.getAttributes());
        assertImmutableAttributes(error);
    }

    @Test
    void givenNullAttributesWhenCreatingValidationErrorThenRejectsExplicitNullMetadata() {
        assertThrows(
                RuntimeException.class,
                () -> new ValidationError("#.age", "min", "Age must be at least 18", null)
        );
    }

    @Test
    void givenTypedAndWildcardAttributeMapsWhenConstructingValidationErrorsThenAcceptsThemAndKeepsDefensiveSnapshots() {
        Map<String, Integer> integerAttributes = new HashMap<>();
        integerAttributes.put("min", 18);
        Map<String, Long> longAttributes = new HashMap<>();
        longAttributes.put("max", 120L);
        Map<String, ? extends Number> wildcardAttributes = longAttributes;

        ValidationError minimum = new ValidationError("#.age", "min", "Minimum required", integerAttributes);
        ValidationError maximum = new ValidationError("#.age", "max", "Maximum exceeded", wildcardAttributes);
        integerAttributes.put("min", 21);
        longAttributes.clear();

        Map<String, Object> minimumSnapshot = minimum.getAttributes();
        Map<String, Object> maximumSnapshot = maximum.getAttributes();
        assertEquals(Collections.singletonMap("min", 18), minimumSnapshot);
        assertEquals(Collections.singletonMap("max", 120L), maximumSnapshot);
        assertTrue(minimumSnapshot.get("min") instanceof Integer);
        assertTrue(maximumSnapshot.get("max") instanceof Long);
        assertImmutableAttributes(minimum);
        assertImmutableAttributes(maximum);
    }

    @Test
    void givenPopulatedAttributesWhenMutatingTheReturnedMapOrItsViewsThenRejectsChangesAndPreservesAllMetadata() {
        ValidationError error = new ValidationError(
                "#.age", "min", "Age must be at least 18", Collections.singletonMap("min", 18)
        );
        Map<String, Object> attributes = error.getAttributes();
        Map.Entry<String, Object> entry = attributes.entrySet().iterator().next();
        Iterator<Map.Entry<String, Object>> entries = attributes.entrySet().iterator();
        entries.next();

        assertImmutableAttributes(error);
        assertAll(
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.remove("min")),
                () -> assertThrows(UnsupportedOperationException.class, attributes::clear),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.replace("min", 21)),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.compute("min", (key, value) -> 21)
                ),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.replaceAll((key, value) -> 21)
                ),
                () -> assertThrows(UnsupportedOperationException.class, () -> entry.setValue(21)),
                () -> assertThrows(UnsupportedOperationException.class, entries::remove),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.keySet().remove("min")),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.values().remove(18))
        );
        assertAll(
                () -> assertEquals(Collections.singletonMap("min", 18), attributes),
                () -> assertEquals(Collections.singletonMap("min", 18), error.getAttributes()),
                () -> assertEquals("#.age", error.getPath()),
                () -> assertEquals("min", error.getCode()),
                () -> assertEquals("Age must be at least 18", error.getMessage())
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("attributeFreeRuleConfigurations")
    void givenRuleOrNotNullOverloadWhenValidationFailsAtRootThenReturnsEmptyImmutableAttributes(
            String signature,
            Consumer<Validator.Builder<String>> configure,
            String expectedCode
    ) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        configure.accept(builder);

        ValidationError error = assertSingleErrorAt(builder.build().validate(null), "#", expectedCode);

        assertEmptyImmutableAttributes(error);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("attributeFreeRuleConfigurations")
    void givenRuleOrNotNullOverloadWhenValidationFailsAtNestedFieldThenReturnsEmptyImmutableAttributes(
            String signature,
            Consumer<Validator.Builder<String>> configure,
            String expectedCode
    ) {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, configure)
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(new Address(null))),
                "#.address.streetName",
                expectedCode
        );

        assertEmptyImmutableAttributes(error);
    }

    @Test
    void givenSharedValidatorIncludedAtTwoFieldPathsWhenReadingAttributesThenPreservesEachPathAndSharedErrorMetadata() {
        Validator<String> shared = Validator.builder(String.class)
                .rule("text.invalid", "Text is invalid", value -> false)
                .build();
        ValidationError original = assertSingleErrorAt(shared.validate("Ada"), "#", "text.invalid");
        Map<String, Object> originalAttributes = original.getAttributes();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .field("alias", Person::getName, alias -> alias.include(shared))
                .build();

        List<ValidationError> errors = parent.validate(new Person(new Address("Main Street")));

        assertErrorsAt(errors, "#.name [text.invalid]", "#.alias [text.invalid]");
        for (ValidationError error : errors) {
            assertEquals("Text is invalid", error.getMessage());
            assertEmptyImmutableAttributes(error);
        }
        assertEmptyImmutableAttributes(original);
        assertEquals(Collections.emptyMap(), originalAttributes);
        assertEquals("#", original.getPath());
        assertEquals("text.invalid", original.getCode());
        assertEquals("Text is invalid", original.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenGuardedRuleWhenGuardPassesAtRootOrFieldThenReturnsEmptyImmutableAttributesAtTheCurrentPath(
            boolean fieldScope
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(
                        value -> true,
                        rules -> rules
                                .rule("text.invalid", "Text is invalid", value -> false)
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, null),
                fieldScope ? "#.name" : "#",
                "text.invalid"
        );

        assertEquals("Text is invalid", error.getMessage());
        assertEmptyImmutableAttributes(error);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenThrowingRuleWhenExecutionFailsAtRootOrFieldThenReturnsImmutableAttributesAndPreservesFailureDetails(
            boolean fieldScope
    ) {
        IllegalStateException failure = new IllegalStateException("rule failed");
        Validator<String> validator = Validator.builder(String.class)
                .rule(value -> {
                    throw failure;
                })
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, "Ada"),
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );

        assertImmutableAttributes(error);
        assertExceptionDetails(error, failure.getClass(), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenThrowingExtractorWhenExecutionFailsAtAFieldOrNestedFieldThenReturnsImmutableAttributesAtTheBlockedPath(
            boolean fieldScope
    ) {
        IllegalStateException failure = new IllegalStateException("extractor failed");
        Function<String, String> extractor = value -> {
            throw failure;
        };
        Validator<String> validator = Validator.builder(String.class)
                .field("value", extractor, value -> value.notNull())
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, "Ada"),
                fieldScope ? "#.name.value" : "#.value",
                "validation.executionFailed"
        );

        assertImmutableAttributes(error);
        assertExceptionDetails(error, failure.getClass(), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenThrowingGuardWhenExecutionFailsAtRootOrFieldThenReturnsImmutableAttributesAndPreservesFailureDetails(
            boolean fieldScope
    ) {
        IllegalStateException failure = new IllegalStateException("guard failed");
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> {
                    throw failure;
                }, rules -> rules.notNull())
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, "Ada"),
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );

        assertImmutableAttributes(error);
        assertExceptionDetails(error, failure.getClass(), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullParentWhenAFieldOrNestedFieldIsBlockedThenReturnsImmutableAttributesAtTheSkippedPath(
            boolean nullRoot
    ) {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> street.notNull())
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(nullRoot ? null : new Person(null)),
                nullRoot ? "#.address" : "#.address.streetName",
                "validation.skipped"
        );

        assertImmutableAttributes(error);
        assertNonblankMessage(error);
    }

    @Test
    void givenOrdinarySkippedAndExecutionFailuresWhenValidatingThenEveryErrorExposesItsOwnImmutableAttributesContract() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("person.invalid", "Person is invalid", person -> false)
                .field("name", Person::getName, name -> name.notNull())
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> street.notNull())
                )
                .onlyIf(person -> {
                    throw new IllegalStateException("guard failed");
                }, rules -> rules.notNull())
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(
                errors,
                "# [person.invalid]",
                "#.name [notNull]",
                "#.address.streetName [validation.skipped]",
                "# [validation.executionFailed]"
        );
        for (ValidationError error : errors) {
            assertImmutableAttributes(error);
            if ("person.invalid".equals(error.getCode()) || "notNull".equals(error.getCode())) {
                assertEquals(Collections.emptyMap(), error.getAttributes());
            }
        }
    }

    @Test
    void givenEarlierErrorAttributesWhenBuilderAndLaterValidationResultsChangeThenPreservesTheOriginalEmptySnapshot() {
        Validator.Builder<String> builder = Validator.builder(String.class)
                .notNull("text.required", "Text is required");
        Validator<String> first = builder.build();
        ValidationError original = assertSingleErrorAt(first.validate(null), "#", "text.required");
        Map<String, Object> attributes = original.getAttributes();

        builder.rule("text.invalid", "Text is invalid", value -> false);
        Validator<String> second = builder.build();
        assertTrue(first.validate("Ada").isEmpty());
        List<ValidationError> laterErrors = second.validate(null);

        assertErrorsAt(laterErrors, "# [text.required]", "# [text.invalid]");
        laterErrors.forEach(ValidatorTest::assertEmptyImmutableAttributes);
        assertEmptyImmutableAttributes(original);
        assertEquals(Collections.emptyMap(), attributes);
        assertEquals("#", original.getPath());
        assertEquals("text.required", original.getCode());
        assertEquals("Text is required", original.getMessage());
        assertEmptyImmutableAttributes(assertSingleErrorAt(first.validate(null), "#", "text.required"));
    }

    // P012: include(validator). Attribute checks are in P011; member traversal
    // has later phases.

    @Test
    void givenTypedReusableValidatorWhenIncludingThenReturnsSameBuilderAndRetainsTypedParentChaining() {
        Validator<Person> shared = Validator.builder(Person.class)
                .rule("name.required", "Name is required", person -> person.getName() != null)
                .build();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        Validator.Builder<Person> returned = parent.include(shared);

        assertSame(parent, returned);
        Validator<Person> validator = returned.rule("age.invalid", person -> person.getAge() >= 18).build();
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertErrorsAt(validator.validate(new Person()), "# [name.required]", "# [age.invalid]");
    }

    @Test
    void givenObjectValidatorWhenIncludingAtPersonRootThenRetainsTypedChainingAndValidatesPersonAndNull() {
        Validator<Object> shared = Validator.builder(Object.class)
                .notNull("value.required", "Value is required")
                .build();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        Validator.Builder<Person> returned = parent.include(shared);

        assertSame(parent, returned);
        Validator<Person> validator = returned
                .rule("age.invalid", person -> person == null || person.getAge() >= 18)
                .build();
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleError(validator.validate(null), "value.required", "Value is required");
        assertSingleErrorAt(
                validator.validate(new Person("Ada", null, 17, Collections.emptyList())),
                "#",
                "age.invalid"
        );
    }

    @Test
    void givenObjectValidatorWhenIncludingAtAddressFieldThenRetainsTypedChildChainingAndReportsAtField() {
        Validator<Object> shared = Validator.builder(Object.class).notNull("value.required").build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .include(shared)
                                .rule("street.required", value -> value == null || value.getStreetName() != null)
                )
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleErrorAt(validator.validate(new Person(null)), "#.address", "value.required");
        assertSingleErrorAt(validator.validate(new Person(new Address(null))), "#.address", "street.required");
    }

    @Test
    void givenCharSequenceValidatorWithNestedFieldWhenIncludingAtStringScopesThenRebasesItsRulesAndRemainsReusable() {
        Validator<CharSequence> shared = Validator.builder(CharSequence.class)
                .rule("text.required", value -> value != null && value.length() > 0)
                .field("length", CharSequence::length, length -> length.rule("length.min", value -> value >= 4))
                .build();
        Validator<String> root = Validator.builder(String.class).include(shared).build();
        Validator<Person> field = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertTrue(root.validate("Augusta").isEmpty());
        assertSingleErrorAt(root.validate("Ada"), "#.length", "length.min");
        assertSingleErrorAt(
                field.validate(new Person(new Address("Main Street"))),
                "#.name.length",
                "length.min"
        );
        assertTrue(field.validate(new Person("Augusta", null, 18, Collections.emptyList())).isEmpty());
        assertSingleErrorAt(shared.validate(new StringBuilder("Ada")), "#.length", "length.min");
    }

    @Test
    void givenWildcardSupertypeValidatorReferenceWhenIncludingTransitivelyThenRetainsStringScopeAndMetadata() {
        Validator<? super String> shared = Validator.builder(CharSequence.class)
                .rule("text.required", "Text is required", value -> value != null && value.length() > 0)
                .build();
        Validator<String> middle = Validator.builder(String.class).include(shared).build();
        Validator<String> outer = Validator.builder(String.class).include(middle).build();

        assertTrue(outer.validate("Ada").isEmpty());
        assertSingleError(outer.validate(""), "text.required", "Text is required");
        assertSingleError(outer.validate(null), "text.required", "Text is required");
    }

    @Test
    void givenEmptyIncludedValidatorWhenValidatingPresentOrNullRootThenReturnsImmutableEmptyResults() {
        Validator<Person> shared = Validator.builder(Person.class).build();
        Validator<Person> validator = Validator.builder(Person.class).include(shared).build();

        List<ValidationError> presentErrors = validator.validate(new Person());
        List<ValidationError> nullErrors = validator.validate(null);

        assertTrue(presentErrors.isEmpty());
        assertTrue(nullErrors.isEmpty());
        ValidationError extraError = new ValidationError("#", "unexpected", "Unexpected error");
        assertThrows(UnsupportedOperationException.class, () -> presentErrors.add(extraError));
        assertThrows(UnsupportedOperationException.class, () -> nullErrors.add(extraError));
    }

    @Test
    void givenIncludedRootAndNestedRulesWhenValidatingThenPreservesTheirPathsCodesAndMessages() {
        Validator<Person> shared = Validator.builder(Person.class)
                .rule("person.invalid", "Person is invalid", person -> false)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.field(
                                "streetName",
                                Address::getStreetName,
                                street -> street.rule("street.invalid", "Street is invalid", value -> false)
                        )
                )
                .build();
        Validator<Person> validator = Validator.builder(Person.class).include(shared).build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(errors, "# [person.invalid]", "#.address.streetName [street.invalid]");
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "person.invalid".equals(error.getCode())
                                        && "Person is invalid".equals(error.getMessage())
                        )
        );
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "street.invalid".equals(error.getCode())
                                        && "Street is invalid".equals(error.getMessage())
                        )
        );
    }

    @Test
    void givenValidatorIncludedAtFieldWhenValidatingThenRebasesRootAndDescendantsExactlyOnce() {
        Validator<Address> shared = Validator.builder(Address.class)
                .rule("address.invalid", "Address is invalid", address -> false)
                .field("road", Address::getStreetName, street -> street.rule("street.invalid", value -> false))
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("postalAddress", Person::getAddress, address -> address.include(shared))
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(errors, "#.postalAddress [address.invalid]", "#.postalAddress.road [street.invalid]");
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "address.invalid".equals(error.getCode())
                                        && "Address is invalid".equals(error.getMessage())
                        )
        );
        assertErrorsAt(
                shared.validate(new Address("Main Street")),
                "# [address.invalid]",
                "#.road [street.invalid]"
        );
    }

    @Test
    void givenTransitivelyIncludedValidatorsWhenAppliedAtFieldThenKeepsOneCurrentNodePath() {
        Validator<String> leaf = Validator.builder(String.class).rule("text.invalid", value -> false).build();
        Validator<String> middle = Validator.builder(String.class).include(leaf).build();
        Validator<String> outer = Validator.builder(String.class).include(middle).build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(outer))
                .build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.name",
                "text.invalid"
        );
        assertSingleErrorAt(outer.validate("Ada"), "#", "text.invalid");
        assertSingleErrorAt(leaf.validate("Ada"), "#", "text.invalid");
    }

    @Test
    void givenRepeatedFieldNamesAcrossIncludedScopesWhenValidatingThenRetainsEveryDeclaredSegment() {
        Validator<Address> shared = Validator.builder(Address.class)
                .field("address", Address::getStreetName, street -> street.rule("street.invalid", value -> false))
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.include(shared))
                .build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address.address",
                "street.invalid"
        );
    }

    @Test
    void givenSameValidatorIncludedTwiceWhenValidatingThenEvaluatesEachInclusionAndRetainsDuplicateFailures() {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .rule("shared.invalid", person -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .build();
        Validator.Builder<Person> parent = Validator.builder(Person.class).include(shared).include(shared);
        assertEquals(0, evaluations.get());
        Validator<Person> validator = parent.build();
        assertEquals(0, evaluations.get());

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(errors, "# [shared.invalid]", "# [shared.invalid]");
        assertEquals(2, evaluations.get());
    }

    @Test
    void givenFailingLocalAndIncludedRulesWhenValidatingThenCollectsEveryIndependentFailureWithoutAssumingOrder() {
        Validator<Person> shared = Validator.builder(Person.class)
                .rule("shared.first", person -> false)
                .rule("shared.second", person -> false)
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("local.first", person -> false)
                .include(shared)
                .rule("local.last", person -> false)
                .build();

        assertErrorsAt(
                validator.validate(new Person()),
                "# [local.first]",
                "# [shared.first]",
                "# [shared.second]",
                "# [local.last]"
        );
    }

    @Test
    void givenIncludedRootPredicateThrowsWhenValidatingThenRecordsFailureAndContinuesIncludedAndOuterRules() {
        AtomicInteger independentRules = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .rule(person -> {
                    throw new IllegalStateException("included predicate failed");
                })
                .rule("shared.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .include(shared)
                .rule("local.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [shared.invalid]", "# [local.invalid]");
        assertEquals(2, independentRules.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing included execution failure"));
        assertExceptionDetails(executionError, IllegalStateException.class, "included predicate failed");
    }

    @Test
    void givenIncludedFieldPredicateThrowsWhenValidatingThenRebasesFailureAndContinuesIndependentRules() {
        Validator<Address> shared = Validator.builder(Address.class)
                .rule(address -> {
                    throw new IllegalArgumentException("included address rule failed");
                })
                .rule("address.invalid", address -> false)
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.include(shared))
                .rule("person.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "#.address [address.invalid]",
                "# [person.invalid]"
        );
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing included field failure"));
        assertExceptionDetails(executionError, IllegalArgumentException.class, "included address rule failed");
    }

    @Test
    void givenIncludedExtractorThrowsWhenValidatingThenRebasesFailureBlocksDescendantsAndContinuesIndependentRules() {
        AtomicInteger descendants = new AtomicInteger();
        Function<Address, String> extractor = address -> {
            throw new IllegalStateException("included extraction failed");
        };
        Validator<Address> shared = Validator.builder(Address.class)
                .field("streetName", extractor, street -> street.rule(value -> {
                    descendants.incrementAndGet();
                    return false;
                }))
                .rule("address.invalid", address -> false)
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.include(shared))
                .rule("person.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(
                errors,
                "#.address.streetName [validation.executionFailed]",
                "#.address [address.invalid]",
                "# [person.invalid]"
        );
        assertEquals(0, descendants.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing included extractor failure"));
        assertExceptionDetails(executionError, IllegalStateException.class, "included extraction failed");
    }

    @Test
    void givenNullRootWhenIncludingNullAwareValidatorThenPassesNullToItsRulesWithoutImplicitPresenceCheck() {
        AtomicReference<Person> observed = new AtomicReference<>(new Person());
        Validator<Person> shared = Validator.builder(Person.class)
                .notNull("person.required")
                .rule("person.absent", person -> {
                    observed.set(person);
                    return person == null;
                })
                .build();
        Validator<Person> validator = Validator.builder(Person.class).include(shared).build();

        assertSingleErrorAt(validator.validate(null), "#", "person.required");
        assertNull(observed.get());
    }

    @Test
    void givenNullRootWhenIncludedValidatorContainsFieldsThenReportsPresenceAndOneSkipPerBlockedField() {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .notNull()
                .field("address", person -> {
                    extractions.incrementAndGet();
                    return person.getAddress();
                }, address -> address.rule(value -> {
                    descendants.incrementAndGet();
                    return false;
                }))
                .build();
        Validator<Person> validator = Validator.builder(Person.class).include(shared).build();

        assertErrorsAt(validator.validate(null), "# [notNull]", "#.address [validation.skipped]");
        assertEquals(0, extractions.get());
        assertEquals(0, descendants.get());
    }

    @Test
    void givenNullExtractedValueWhenIncludingNullAwareValidatorThenReportsPresenceAndSkipsOnlyItsDescendantField() {
        AtomicReference<Address> observed = new AtomicReference<>(new Address("Main Street"));
        Validator<Address> shared = Validator.builder(Address.class)
                .notNull("address.required")
                .rule("address.absent", address -> {
                    observed.set(address);
                    return address == null;
                })
                .field("streetName", Address::getStreetName, street -> street.notNull())
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.include(shared))
                .build();

        assertErrorsAt(
                validator.validate(new Person(null)),
                "#.address [address.required]",
                "#.address.streetName [validation.skipped]"
        );
        assertNull(observed.get());
    }

    @Test
    void givenNullParentWhenFieldContainsIncludedValidatorThenSkipsFieldOnceWithoutExecutingItsExtractorOrIncludedRules() {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Address> shared = Validator.builder(Address.class)
                .rule(address -> {
                    evaluations.incrementAndGet();
                    return false;
                })
                .field("streetName", Address::getStreetName, street -> street.notNull())
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", person -> {
                    extractions.incrementAndGet();
                    return person.getAddress();
                }, address -> address.include(shared))
                .build();

        assertSingleErrorAt(validator.validate(null), "#.address", "validation.skipped");
        assertEquals(0, extractions.get());
        assertEquals(0, evaluations.get());
    }

    @Test
    void givenNullFieldValueWhenIncludedPredicateDereferencesItThenReportsExecutionFailureAtCurrentField() {
        Validator<String> shared = Validator.builder(String.class).rule(value -> value.length() > 0).build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person()),
                "#.name",
                "validation.executionFailed"
        );
        assertExceptionDetails(error, NullPointerException.class, null);
    }

    @Test
    void givenEmptyValidatorIncludedAtFieldWhenValidatingThenAcceptsNullFieldButStillReportsBlockedParentTraversal() {
        Validator<String> shared = Validator.builder(String.class).build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleErrorAt(validator.validate(null), "#.name", "validation.skipped");
    }

    @Test
    void givenSourceBuilderChangesAfterInclusionWhenBuildingParentThenUsesAlreadyBuiltIncludedSnapshot() {
        Validator.Builder<Person> source = Validator.builder(Person.class).rule("original", person -> false);
        Validator<Person> shared = source.build();
        Validator.Builder<Person> parent = Validator.builder(Person.class).include(shared);

        source.rule("added.before.outer.build", person -> false);
        Validator<Person> validator = parent.build();
        source.rule("added.after.outer.build", person -> false);

        assertSingleErrorAt(validator.validate(new Person()), "#", "original");
        assertSingleErrorAt(shared.validate(new Person()), "#", "original");
        assertErrorsAt(
                source.build().validate(new Person()),
                "# [original]",
                "# [added.before.outer.build]",
                "# [added.after.outer.build]"
        );
    }

    @Test
    void givenMoreInclusionsAndRulesAfterParentBuildWhenValidatingThenEarlierValidatorAndSharedTemplatesStayIsolated() {
        Validator<Person> firstShared = Validator.builder(Person.class).rule("first.shared", person -> false).build();
        Validator<Person> secondShared = Validator.builder(Person.class).rule("second.shared", person -> false).build();
        Validator.Builder<Person> parent = Validator.builder(Person.class).include(firstShared);
        Validator<Person> first = parent.build();

        parent.include(secondShared).rule("local.invalid", person -> false);
        Validator<Person> second = parent.build();

        assertSingleErrorAt(first.validate(new Person()), "#", "first.shared");
        assertErrorsAt(
                second.validate(new Person()),
                "# [first.shared]",
                "# [second.shared]",
                "# [local.invalid]"
        );
        assertSingleErrorAt(firstShared.validate(new Person()), "#", "first.shared");
        assertSingleErrorAt(secondShared.validate(new Person()), "#", "second.shared");
    }

    @Test
    void givenSameValidatorIncludedAtDifferentParentPathsWhenValidatingRepeatedlyThenNeverMutatesItsRootOrOtherPaths() {
        Validator<String> shared = Validator.builder(String.class).rule("text.invalid", value -> false).build();
        Validator<Person> first = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();
        Validator<Person> second = Validator.builder(Person.class)
                .field("alias", Person::getName, name -> name.include(shared))
                .build();
        Person person = new Person(new Address("Main Street"));

        List<ValidationError> firstErrors = first.validate(person);
        List<ValidationError> secondErrors = second.validate(person);

        assertSingleErrorAt(firstErrors, "#.name", "text.invalid");
        assertSingleErrorAt(secondErrors, "#.alias", "text.invalid");
        assertSingleErrorAt(shared.validate("Ada"), "#", "text.invalid");
        assertSingleErrorAt(first.validate(person), "#.name", "text.invalid");
        assertSingleErrorAt(firstErrors, "#.name", "text.invalid");
        assertSingleErrorAt(secondErrors, "#.alias", "text.invalid");
    }

    @Test
    void givenIncludedAndLocalFailuresWhenValidatingDifferentInputsThenKeepsResultsImmutableAndCallLocal() {
        Validator<String> shared = Validator.builder(String.class)
                .rule("text.short", value -> value.length() >= 4)
                .build();
        Validator<String> validator = Validator.builder(String.class)
                .include(shared)
                .rule("local.invalid", value -> false)
                .build();

        List<ValidationError> first = validator.validate("Ada");
        List<ValidationError> second = validator.validate("Augusta");
        List<ValidationError> third = validator.validate("Ada");
        List<ValidationError> sourceErrors = shared.validate("Ada");

        assertErrorsAt(first, "# [text.short]", "# [local.invalid]");
        assertSingleErrorAt(second, "#", "local.invalid");
        assertErrorsAt(third, "# [text.short]", "# [local.invalid]");
        assertSingleErrorAt(sourceErrors, "#", "text.short");
        assertTrue(shared.validate("Augusta").isEmpty());
        ValidationError extraError = new ValidationError("#", "unexpected", "Unexpected error");
        assertThrows(UnsupportedOperationException.class, () -> first.add(extraError));
        assertThrows(UnsupportedOperationException.class, second::clear);
        assertThrows(UnsupportedOperationException.class, () -> third.remove(0));
        assertThrows(UnsupportedOperationException.class, () -> sourceErrors.add(extraError));
    }

    @Test
    void givenPrebuiltValidatorWithNestedRulesWhenIncludingAndBuildingRepeatedlyThenExecutesOnlyDuringValidation() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .field("name", person -> {
                    extractions.incrementAndGet();
                    return person.getName();
                }, name -> {
                    configurations.incrementAndGet();
                    name.rule("name.invalid", value -> {
                        evaluations.incrementAndGet();
                        return false;
                    });
                })
                .build();
        Validator.Builder<Person> parent = Validator.builder(Person.class).include(shared);

        assertEquals(1, configurations.get());
        assertEquals(0, extractions.get());
        assertEquals(0, evaluations.get());
        Validator<Person> first = parent.build();
        Validator<Person> second = parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, extractions.get());
        assertEquals(0, evaluations.get());

        Person person = new Person(new Address("Main Street"));
        assertSingleErrorAt(first.validate(person), "#.name", "name.invalid");
        assertSingleErrorAt(second.validate(person), "#.name", "name.invalid");
        assertSingleErrorAt(shared.validate(person), "#.name", "name.invalid");
        assertEquals(1, configurations.get());
        assertEquals(3, extractions.get());
        assertEquals(3, evaluations.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenIncludedPredicateThrowsJvmErrorWhenValidatingRootOrFieldThenPropagatesSameError(boolean fieldScope) {
        AssertionError failure = new AssertionError("fatal included predicate failure");
        Validator<String> shared = Validator.builder(String.class).rule(value -> {
            throw failure;
        }).build();
        Validator.Builder<String> parent = Validator.builder(String.class);
        if (fieldScope) {
            parent.field("value", Function.identity(), value -> value.include(shared));
        } else {
            parent.include(shared);
        }
        Validator<String> validator = parent.build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate("Ada")));
    }

    @Test
    void givenIncludedExtractorThrowsJvmErrorWhenValidatingNestedFieldThenPropagatesSameError() {
        AssertionError failure = new AssertionError("fatal included extractor failure");
        Function<Address, String> extractor = address -> {
            throw failure;
        };
        Validator<Address> shared = Validator.builder(Address.class)
                .field("streetName", extractor, street -> street.notNull())
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.include(shared))
                .build();

        assertSame(
                failure,
                assertThrows(AssertionError.class, () -> validator.validate(new Person(new Address("Main Street"))))
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullIncludedValidatorWhenConfiguringRootOrFieldThenRejectsConfigurationNoLaterThanBuild(
            boolean fieldScope
    ) {
        Validator<String> shared = null;

        assertThrows(RuntimeException.class, () -> {
            Validator.Builder<String> parent = Validator.builder(String.class);
            if (fieldScope) {
                parent.field("value", Function.identity(), value -> value.include(shared));
            } else {
                parent.include(shared);
            }
            parent.build();
        });
    }

    // P013: onlyIf(condition, rules). Attribute checks are in P011; member
    // traversal has later phases.

    @Test
    void givenTypedGuardAndRulesWhenConfiguringOnlyIfThenReturnsSameParentBuilderAndPreservesTypedChaining() {
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        Validator.Builder<Person> returned = parent.onlyIf(
                person -> person.getAge() >= 18,
                rules -> rules.rule("name.required", person -> person.getName() != null)
        );

        assertSame(parent, returned);
        Validator<Person> validator = returned.rule("age.invalid", person -> person.getAge() >= 0).build();
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleErrorAt(
                validator.validate(new Person(null, null, 18, Collections.emptyList())),
                "#",
                "name.required"
        );
        assertSingleErrorAt(
                validator.validate(new Person(null, null, -1, Collections.emptyList())),
                "#",
                "age.invalid"
        );
    }

    @Test
    void givenSupertypePredicateWhenConfiguringOnlyIfThenRetainsStringScopeForGuardedRules() {
        Predicate<CharSequence> nonEmpty = value -> value != null && value.length() > 0;
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(nonEmpty, rules -> rules.rule("text.short", value -> value.substring(0).length() >= 3))
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertTrue(validator.validate("").isEmpty());
        assertTrue(validator.validate("Ada").isEmpty());
        assertSingleErrorAt(validator.validate("Al"), "#", "text.short");
    }

    @Test
    void givenSupertypeBuilderConsumerWhenConfiguringOnlyIfThenAppliesItsRulesAtTheCurrentNode() {
        Consumer<Validator.Builder<?>> requirePresence = rules -> rules.notNull("value.required");
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> true, requirePresence)
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
        assertSingleErrorAt(validator.validate(null), "#", "value.required");
    }

    @Test
    void givenFalseGuardWhenValidatingThenSilentlySkipsRulesFieldsInclusionsAndNestedGuards() {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class).rule(person -> {
            descendants.incrementAndGet();
            throw new AssertionError("Included rule must remain skipped");
        }).build();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    return false;
                },
                        rules -> rules
                                .notNull()
                                .rule(person -> {
                                    descendants.incrementAndGet();
                                    throw new AssertionError("Guarded rule must remain skipped");
                                })
                                .field("address", person -> {
                                    descendants.incrementAndGet();
                                    throw new AssertionError("Guarded extractor must remain skipped");
                                }, address -> address.notNull())
                                .include(shared)
                                .onlyIf(person -> {
                                    descendants.incrementAndGet();
                                    throw new AssertionError("Nested guard must remain skipped");
                                }, nested -> nested.notNull())
                )
                .rule("outside.invalid", person -> false)
                .build();

        assertSingleErrorAt(validator.validate(null), "#", "outside.invalid");
        assertEquals(1, guards.get());
        assertEquals(0, descendants.get());
    }

    @Test
    void givenTrueGuardWithMultipleRulesWhenValidatingThenEvaluatesGuardOnceAndCollectsEveryGuardedAndOutsideFailure() {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger rules = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    return true;
                },
                        guarded -> guarded
                                .rule("guarded.first", person -> {
                                    rules.incrementAndGet();
                                    return false;
                                })
                                .rule(person -> {
                                    rules.incrementAndGet();
                                    return true;
                                })
                                .rule("guarded.last", person -> {
                                    rules.incrementAndGet();
                                    return false;
                                })
                )
                .rule("outside.invalid", person -> false)
                .build();

        assertErrorsAt(
                validator.validate(new Person()),
                "# [guarded.first]",
                "# [guarded.last]",
                "# [outside.invalid]"
        );
        assertEquals(1, guards.get());
        assertEquals(3, rules.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenEmptyGuardedBlockWhenValidatingNullThenStillEvaluatesGuardOnceAndReturnsImmutableEmptyResult(
            boolean active
    ) {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger configurations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    assertNull(person);
                    return active;
                }, rules -> configurations.incrementAndGet())
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertTrue(errors.isEmpty());
        assertEquals(1, guards.get());
        assertEquals(1, configurations.get());
        assertThrows(
                UnsupportedOperationException.class,
                () -> errors.add(new ValidationError("#", "unexpected", "Unexpected error"))
        );
    }

    @Test
    void givenRepeatedParentBuildsWhenUsingOnlyIfThenConfiguresBlockOnceAndEvaluatesOnlyDuringValidation() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger rules = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    return true;
                }, guarded -> {
                    configurations.incrementAndGet();
                    guarded.rule("guarded.invalid", person -> {
                        rules.incrementAndGet();
                        return false;
                    });
                });

        assertEquals(1, configurations.get());
        assertEquals(0, guards.get());
        assertEquals(0, rules.get());
        Validator<Person> first = parent.build();
        Validator<Person> second = parent.build();
        assertEquals(1, configurations.get());
        assertEquals(0, guards.get());
        assertEquals(0, rules.get());

        assertSingleErrorAt(first.validate(new Person()), "#", "guarded.invalid");
        assertSingleErrorAt(second.validate(new Person()), "#", "guarded.invalid");
        assertEquals(1, configurations.get());
        assertEquals(2, guards.get());
        assertEquals(2, rules.get());
    }

    @Test
    void givenDifferentInputsAcrossCallsWhenUsingOnlyIfThenReevaluatesGuardAndKeepsPriorResultsImmutableAndIsolated() {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger rules = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    return person != null && person.getAge() >= 18;
                }, guarded -> guarded.rule("adult.invalid", person -> {
                    rules.incrementAndGet();
                    return false;
                }))
                .build();

        List<ValidationError> first = validator.validate(new Person(new Address("Main Street")));
        List<ValidationError> second = validator.validate(new Person("Ada", null, 17, Collections.emptyList()));
        List<ValidationError> third = validator.validate(null);
        List<ValidationError> fourth = validator.validate(new Person(new Address("Main Street")));

        assertSingleErrorAt(first, "#", "adult.invalid");
        assertTrue(second.isEmpty());
        assertTrue(third.isEmpty());
        assertSingleErrorAt(fourth, "#", "adult.invalid");
        assertEquals(4, guards.get());
        assertEquals(2, rules.get());
        ValidationError extraError = new ValidationError("#", "unexpected", "Unexpected error");
        assertThrows(UnsupportedOperationException.class, () -> first.add(extraError));
        assertThrows(UnsupportedOperationException.class, () -> second.add(extraError));
        assertThrows(UnsupportedOperationException.class, () -> third.add(extraError));
        assertThrows(UnsupportedOperationException.class, fourth::clear);
    }

    @Test
    void givenSamePredicateInTwoOnlyIfBlocksWhenValidatingThenEvaluatesEachBlockAndRetainsDuplicateFailures() {
        AtomicInteger guards = new AtomicInteger();
        Predicate<Person> condition = person -> {
            guards.incrementAndGet();
            return true;
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(condition, rules -> rules.rule("duplicate", person -> false))
                .onlyIf(condition, rules -> rules.rule("duplicate", person -> false))
                .build();

        assertErrorsAt(validator.validate(new Person()), "# [duplicate]", "# [duplicate]");
        assertEquals(2, guards.get());
    }

    @Test
    void givenActiveAndInactiveSiblingBlocksWhenValidatingThenGuardsOnlyTheirOwnRules() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("outside.first", person -> false)
                .onlyIf(person -> false, rules -> rules.rule("inactive", person -> false))
                .onlyIf(person -> true, rules -> rules.rule("active", person -> false))
                .rule("outside.last", person -> false)
                .build();

        assertErrorsAt(
                validator.validate(new Person()),
                "# [outside.first]",
                "# [active]",
                "# [outside.last]"
        );
    }

    @Test
    void givenOnlyIfAtAddressFieldWhenGuardIsTrueThenPreservesCurrentAndDescendantPathsAndIncludedMetadata() {
        Validator<Address> shared = Validator.builder(Address.class)
                .rule("included.invalid", "Included address is invalid", address -> false)
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.onlyIf(
                                value -> true,
                                rules -> rules
                                        .rule("address.invalid", "Address is invalid", value -> false)
                                        .field(
                                                "streetName",
                                                Address::getStreetName,
                                                street -> street
                                                        .rule("street.invalid", "Street is invalid", value -> false)
                                        )
                                        .include(shared)
                        )
                )
                .rule("person.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(
                errors,
                "#.address [address.invalid]",
                "#.address.streetName [street.invalid]",
                "#.address [included.invalid]",
                "# [person.invalid]"
        );
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "address.invalid".equals(error.getCode())
                                        && "Address is invalid".equals(error.getMessage())
                        )
        );
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "included.invalid".equals(error.getCode())
                                        && "Included address is invalid".equals(error.getMessage())
                        )
        );
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "street.invalid".equals(error.getCode())
                                        && "Street is invalid".equals(error.getMessage())
                        )
        );
    }

    @Test
    void givenReusableValidatorContainingOnlyIfWhenIncludedAtDifferentScopesThenRebasesWithoutMutatingItsRoot() {
        Validator<String> shared = Validator.builder(String.class)
                .onlyIf(
                        value -> value != null,
                        rules -> rules
                                .rule("text.short", "Text is too short", value -> value.length() >= 4)
                )
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        ValidationError fieldError = assertSingleErrorAt(
                parent.validate(new Person(new Address("Main Street"))),
                "#.name",
                "text.short"
        );
        assertEquals("Text is too short", fieldError.getMessage());
        assertSingleError(shared.validate("Ada"), "text.short", "Text is too short");
        assertTrue(parent.validate(new Person()).isEmpty());
        assertTrue(shared.validate(null).isEmpty());
        assertSingleErrorAt(parent.validate(new Person(new Address("Main Street"))), "#.name", "text.short");
    }

    @Test
    void givenParameterizedCollectionFieldWhenUsingOnlyIfThenRetainsElementTypeAndGuardsTheWholeCollection() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "aliases",
                        Person::getAliases,
                        aliases -> aliases.onlyIf(
                                values -> values != null && !values.isEmpty(),
                                rules -> rules
                                        .rule(
                                                "aliases.invalid",
                                                values -> values.stream()
                                                        .allMatch(value -> value != null && !value.trim().isEmpty())
                                        )
                        )
                )
                .build();

        assertTrue(validator.validate(new Person("Ada", null, 18, null)).isEmpty());
        assertTrue(validator.validate(new Person("Ada", null, 18, Collections.emptyList())).isEmpty());
        assertTrue(validator.validate(new Person("Ada", null, 18, Arrays.asList("Ada", "Augusta"))).isEmpty());
        assertSingleErrorAt(
                validator.validate(new Person("Ada", null, 18, Arrays.asList("Ada", "   "))),
                "#.aliases",
                "aliases.invalid"
        );
    }

    @ParameterizedTest
    @CsvSource({ "false,true", "true,false", "true,true" })
    void givenNestedOnlyIfBlocksWhenValidatingThenEvaluatesInnerGuardOnlyWhenOuterGuardIsTrue(
            boolean outerActive,
            boolean innerActive
    ) {
        AtomicInteger outerGuards = new AtomicInteger();
        AtomicInteger innerGuards = new AtomicInteger();
        AtomicInteger rules = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    outerGuards.incrementAndGet();
                    return outerActive;
                }, outer -> outer.onlyIf(person -> {
                    innerGuards.incrementAndGet();
                    return innerActive;
                }, inner -> inner.rule("nested.invalid", person -> {
                    rules.incrementAndGet();
                    return false;
                })))
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        if (outerActive && innerActive) {
            assertSingleErrorAt(errors, "#", "nested.invalid");
        } else {
            assertTrue(errors.isEmpty());
        }
        assertEquals(1, outerGuards.get());
        assertEquals(outerActive ? 1 : 0, innerGuards.get());
        assertEquals(outerActive && innerActive ? 1 : 0, rules.get());
    }

    @Test
    void givenNullRootAndNullAwareFalseGuardWhenValidatingThenSuppressesOtherwiseBlockedFieldTraversal() {
        AtomicReference<Person> observed = new AtomicReference<>(new Person());
        AtomicInteger extractions = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    observed.set(person);
                    return person != null;
                },
                        rules -> rules
                                .notNull()
                                .field("address", person -> {
                                    extractions.incrementAndGet();
                                    return person.getAddress();
                                }, address -> address.notNull())
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertNull(observed.get());
        assertEquals(0, extractions.get());
    }

    @Test
    void givenNullRootAndTrueGuardWhenValidatingThenPassesNullToRulesAndReportsPresenceAndOneBlockedField() {
        AtomicReference<Person> observed = new AtomicReference<>(new Person());
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        rules -> rules
                                .notNull("person.required")
                                .rule("person.absent", person -> {
                                    observed.set(person);
                                    return person == null;
                                })
                                .field("address", Person::getAddress, address -> address.notNull())
                )
                .build();

        assertErrorsAt(validator.validate(null), "# [person.required]", "#.address [validation.skipped]");
        assertNull(observed.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullScopeWhenOnlyIfGuardDereferencesItThenRecordsExecutionFailureAndSkipsItsBlock(boolean fieldScope) {
        AtomicInteger guardedRules = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> value.length() > 0, rules -> rules.rule(value -> {
                    guardedRules.incrementAndGet();
                    return false;
                }))
                .rule("outside.invalid", value -> false)
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, null);
        String path = fieldScope ? "#.name" : "#";

        assertErrorsAt(errors, path + " [validation.executionFailed]", path + " [outside.invalid]");
        assertEquals(0, guardedRules.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing null-guard execution failure"));
        assertExceptionDetails(error, NullPointerException.class, null);
    }

    @Test
    void givenNullAddressAndFalseGuardWhenValidatingThenEntersNullableScopeAndSilentlySkipsItsDescendants() {
        AtomicInteger guards = new AtomicInteger();
        AtomicReference<Address> observed = new AtomicReference<>(new Address("Main Street"));
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.onlyIf(value -> {
                    guards.incrementAndGet();
                    observed.set(value);
                    return value != null;
                }, rules -> rules.notNull().field("streetName", Address::getStreetName, street -> street.notNull())))
                .build();

        assertTrue(validator.validate(new Person(null)).isEmpty());
        assertEquals(1, guards.get());
        assertNull(observed.get());
    }

    @Test
    void givenNullAddressAndTrueGuardWhenValidatingThenReportsPresenceAtFieldAndOneSkipAtItsDescendant() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.onlyIf(
                                value -> true,
                                rules -> rules
                                        .notNull("address.required")
                                        .field("streetName", Address::getStreetName, street -> street.notNull())
                        )
                )
                .build();

        assertErrorsAt(
                validator.validate(new Person(null)),
                "#.address [address.required]",
                "#.address.streetName [validation.skipped]"
        );
    }

    @Test
    void givenNullParentWhenFieldContainsOnlyIfThenReportsOneBlockedFieldWithoutEvaluatingItsGuard() {
        AtomicInteger guards = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.onlyIf(value -> {
                    guards.incrementAndGet();
                    return false;
                }, rules -> rules.notNull()))
                .build();

        assertSingleErrorAt(validator.validate(null), "#.address", "validation.skipped");
        assertEquals(0, guards.get());
    }

    @Test
    void givenNullAddressWithPresenceRuleAndNullAwareGuardWhenValidatingThenEvaluatesGuardAndSuppressesDescendantSkip() {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.notNull().onlyIf(value -> {
                            guards.incrementAndGet();
                            return value != null;
                        }, rules -> rules.field("streetName", value -> {
                            extractions.incrementAndGet();
                            return value.getStreetName();
                        }, street -> street.notNull()))
                )
                .build();

        assertSingleErrorAt(validator.validate(new Person(null)), "#.address", "notNull");
        assertEquals(1, guards.get());
        assertEquals(0, extractions.get());
    }

    @Test
    void givenThrowingRootGuardWhenValidatingThenReportsOneExecutionFailureAndContinuesOutsideRules() {
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> {
                    guards.incrementAndGet();
                    throw new IllegalStateException("root guard failed");
                },
                        rules -> rules
                                .rule(person -> {
                                    descendants.incrementAndGet();
                                    return false;
                                })
                                .field("address", person -> {
                                    descendants.incrementAndGet();
                                    return person.getAddress();
                                }, address -> address.notNull())
                )
                .rule("outside.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [outside.invalid]");
        assertEquals(1, guards.get());
        assertEquals(0, descendants.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing root guard failure"));
        assertExceptionDetails(error, IllegalStateException.class, "root guard failed");
    }

    @Test
    void givenThrowingFieldGuardWhenValidatingThenReportsAtFieldAndContinuesIndependentChildAndRootRules() {
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.onlyIf(value -> {
                            throw new IllegalArgumentException("address guard failed");
                        }, rules -> rules.rule(value -> {
                            descendants.incrementAndGet();
                            return false;
                        })).rule("address.invalid", value -> false)
                )
                .rule("person.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "#.address [address.invalid]",
                "# [person.invalid]"
        );
        assertEquals(0, descendants.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing field guard failure"));
        assertExceptionDetails(error, IllegalArgumentException.class, "address guard failed");
    }

    @Test
    void givenThrowingNestedGuardWhenValidatingThenSkipsOnlyItsBlockAndContinuesOuterGuardedAndRootRules() {
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        outer -> outer
                                .onlyIf(person -> {
                                    throw new IllegalStateException("nested guard failed");
                                }, inner -> inner.rule(person -> {
                                    descendants.incrementAndGet();
                                    return false;
                                }))
                                .rule("outer.guarded.invalid", person -> false)
                                .onlyIf(person -> true, sibling -> sibling.rule("sibling.invalid", person -> false))
                )
                .rule("root.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(
                errors,
                "# [validation.executionFailed]",
                "# [outer.guarded.invalid]",
                "# [sibling.invalid]",
                "# [root.invalid]"
        );
        assertEquals(0, descendants.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing nested guard failure"));
        assertExceptionDetails(error, IllegalStateException.class, "nested guard failed");
    }

    @ParameterizedTest
    @CsvSource(value = { "false,<null>", "false,guard failed", "true,<null>",
            "true,guard failed" }, nullValues = "<null>")
    void givenAnonymousGuardExceptionWhenValidatingRootOrFieldThenReportsBinaryClassNameAndContinuesOutsideRules(
            boolean fieldScope,
            String message
    ) {
        RuntimeException failure = new RuntimeException(message) {
            private static final long serialVersionUID = 1L;
        };
        AtomicInteger descendants = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> {
                    throw failure;
                }, rules -> rules.rule(value -> {
                    descendants.incrementAndGet();
                    return false;
                }))
                .rule("outside.invalid", value -> false)
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, "Ada");
        String path = fieldScope ? "#.name" : "#";

        assertErrorsAt(errors, path + " [validation.executionFailed]", path + " [outside.invalid]");
        assertEquals(0, descendants.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing anonymous guard failure"));
        assertExceptionDetails(error, failure.getClass(), message);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenGuardExceptionWithThrowingMessageWhenValidatingRootOrFieldThenReportsOriginalTypeAndContinues(
            boolean fieldScope
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> {
                    throw new ThrowingMessageException();
                }, rules -> rules.notNull())
                .rule("outside.invalid", value -> false)
                .build();

        List<ValidationError> errors = assertDoesNotThrow(
                () -> validateAtRootOrNameField(validator, fieldScope, "Ada")
        );
        String path = fieldScope ? "#.name" : "#";

        assertErrorsAt(errors, path + " [validation.executionFailed]", path + " [outside.invalid]");
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing guarded message-lookup failure"));
        assertExceptionDetails(error, ThrowingMessageException.class, null);
    }

    @Test
    void givenTrueGuardAndThrowingGuardedPredicateWhenValidatingThenContinuesOtherGuardedAndOutsideRules() {
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        rules -> rules
                                .rule(person -> {
                                    throw new IllegalStateException("guarded predicate failed");
                                })
                                .rule("guarded.invalid", person -> false)
                )
                .rule("outside.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [guarded.invalid]", "# [outside.invalid]");
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing guarded predicate failure"));
        assertExceptionDetails(error, IllegalStateException.class, "guarded predicate failed");
    }

    @Test
    void givenTrueGuardAndThrowingGuardedExtractorWhenValidatingThenBlocksOnlyThatFieldAndContinuesIndependentRules() {
        AtomicInteger descendants = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            throw new IllegalStateException("guarded extraction failed");
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        rules -> rules
                                .field("address", extractor, address -> address.rule(value -> {
                                    descendants.incrementAndGet();
                                    return false;
                                }))
                                .rule("guarded.invalid", person -> false)
                )
                .rule("outside.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "# [guarded.invalid]",
                "# [outside.invalid]"
        );
        assertEquals(0, descendants.get());
        ValidationError error = errors.stream()
                .filter(value -> "validation.executionFailed".equals(value.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing guarded extractor failure"));
        assertExceptionDetails(error, IllegalStateException.class, "guarded extraction failed");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenGuardThrowsJvmErrorWhenValidatingRootOrFieldThenPropagatesSameError(boolean fieldScope) {
        AssertionError failure = new AssertionError("fatal guard failure");
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> {
                    throw failure;
                }, rules -> rules.notNull())
                .build();

        assertSame(
                failure,
                assertThrows(AssertionError.class, () -> validateAtRootOrNameField(validator, fieldScope, "Ada"))
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenTrueGuardWhenGuardedPredicateOrExtractorThrowsJvmErrorThenPropagatesSameError(boolean extractorFailure) {
        AssertionError failure = new AssertionError("fatal guarded validation failure");
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> true, rules -> {
                    if (extractorFailure) {
                        Function<String, Integer> extractor = value -> {
                            throw failure;
                        };
                        rules.field("length", extractor, length -> length.notNull());
                    } else {
                        rules.rule(value -> {
                            throw failure;
                        });
                    }
                })
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate("Ada")));
    }

    @Test
    void givenNullOnlyIfConditionWhenConfiguringThenRejectsBeforeInvokingRulesCallback() {
        Predicate<Person> condition = null;
        AtomicInteger configurations = new AtomicInteger();

        assertThrows(RuntimeException.class, () -> Validator.builder(Person.class).onlyIf(condition, rules -> {
            configurations.incrementAndGet();
            rules.notNull();
        }));
        assertEquals(0, configurations.get());
    }

    @Test
    void givenNullOnlyIfRulesCallbackWhenConfiguringThenRejectsWithoutEvaluatingGuard() {
        Consumer<Validator.Builder<Person>> callback = null;
        AtomicInteger guards = new AtomicInteger();

        assertThrows(RuntimeException.class, () -> Validator.builder(Person.class).onlyIf(person -> {
            guards.incrementAndGet();
            return true;
        }, callback).build());
        assertEquals(0, guards.get());
    }

    @Test
    void givenInvalidRuleUnderFalseGuardWhenConfiguringThenRejectsTemplateWithoutEvaluatingGuard() {
        AtomicInteger guards = new AtomicInteger();

        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).onlyIf(person -> {
                    guards.incrementAndGet();
                    return false;
                }, rules -> rules.rule("", person -> true)).build()
        );
        assertEquals(0, guards.get());
    }

    @Test
    void givenThrowingRulesCallbackUnderFalseGuardWhenConfiguringThenPropagatesSameFailureWithoutEvaluatingGuard() {
        IllegalStateException failure = new IllegalStateException("invalid guarded configuration");
        AtomicInteger guards = new AtomicInteger();

        assertSame(
                failure,
                assertThrows(IllegalStateException.class, () -> Validator.builder(Person.class).onlyIf(person -> {
                    guards.incrementAndGet();
                    return false;
                }, rules -> {
                    throw failure;
                }))
        );
        assertEquals(0, guards.get());
    }

    @Test
    void givenGuardedBuilderChangedAfterRegistrationWhenBuildingParentThenIncludesChangesMadeBeforeOuterBuild() {
        AtomicReference<Validator.Builder<Person>> guarded = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class).onlyIf(person -> true, guarded::set);

        assertNotNull(guarded.get(), "Guarded rules must be configured before the outer build");
        guarded.get().rule("added.before.build", person -> false);
        Validator<Person> validator = parent.build();

        assertSingleErrorAt(validator.validate(new Person()), "#", "added.before.build");
    }

    @Test
    void givenDeepGuardedBuilderChangedBeforeOuterBuildWhenBuildingParentThenIncludesNestedChanges() {
        AtomicReference<Validator.Builder<String>> nested = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        rules -> rules
                                .field("name", Person::getName, name -> name.onlyIf(value -> true, nested::set))
                );

        assertNotNull(nested.get(), "Nested guarded rules must be configured before the outer build");
        nested.get().rule("deep.added.before.build", value -> false);
        Validator<Person> validator = parent.build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.name",
                "deep.added.before.build"
        );
    }

    @Test
    void givenGuardedBuilderChangesBetweenParentBuildsWhenValidatingThenEarlierSnapshotsKeepOriginalRules() {
        AtomicReference<Validator.Builder<Person>> guarded = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class).onlyIf(person -> true, rules -> {
            guarded.set(rules);
            rules.rule("original", person -> false);
        });
        assertNotNull(guarded.get(), "Guarded rules must be configured before the outer build");
        Validator<Person> first = parent.build();

        guarded.get().rule("added.second", person -> false);
        parent.rule("outside.second", person -> false);
        Validator<Person> second = parent.build();
        guarded.get().rule("unbuilt", person -> false);

        assertSingleErrorAt(first.validate(new Person()), "#", "original");
        assertErrorsAt(
                second.validate(new Person()),
                "# [original]",
                "# [added.second]",
                "# [outside.second]"
        );
    }

    @Test
    void givenDeepGuardedBuilderChangesBetweenBuildsWhenValidatingThenEachValidatorKeepsItsRecursiveSnapshot() {
        AtomicReference<Validator.Builder<String>> nested = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .onlyIf(
                        person -> true,
                        rules -> rules.field(
                                "name",
                                Person::getName,
                                name -> name
                                        .onlyIf(value -> true, inner -> {
                                            nested.set(inner);
                                            inner.rule("original", value -> false);
                                        })
                        )
                );
        assertNotNull(nested.get(), "Nested guarded rules must be configured before the outer build");
        Validator<Person> first = parent.build();

        nested.get().rule("added.second", value -> false);
        Validator<Person> second = parent.build();
        nested.get().rule("unbuilt", value -> false);
        Person person = new Person(new Address("Main Street"));

        assertSingleErrorAt(first.validate(person), "#.name", "original");
        assertErrorsAt(second.validate(person), "#.name [original]", "#.name [added.second]");
    }

    @Test
    void givenTrueGuardAndNullAcceptingRuleWhenValidatingNullThenAddsNoImplicitPresenceOrSkippedError() {
        Validator<Person> validator = Validator.builder(Person.class)
                .onlyIf(person -> true, rules -> rules.rule("person.absent", Objects::isNull))
                .build();

        assertTrue(validator.validate(null).isEmpty());
    }

    @Test
    void givenSharedGuardedValidatorWhenValidatingConcurrentlyThenKeepsDecisionsCountsAndNestedResultsCallLocal()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                null,
                new Person(),
                new Person(new Address("Main Street")),
                new Person("Augusta", null, 18, Collections.emptyList())
        );
        String[][] expectedErrors = {
                { "#.name [validation.skipped]" },
                {},
                { "#.name [name.short]", "#.name.length [length.short]" },
                {}
        };
        AtomicInteger guards = new AtomicInteger();
        AtomicInteger guardedRules = new AtomicInteger();
        CyclicBarrier validationBarrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .onlyIf(value -> {
                    guards.incrementAndGet();
                    return value != null;
                },
                        rules -> rules
                                .rule("name.short", value -> {
                                    guardedRules.incrementAndGet();
                                    return value.length() >= 4;
                                })
                                .field(
                                        "length",
                                        String::length,
                                        length -> length.rule("length.short", value -> value >= 4)
                                )
                )
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .rule(person -> {
                    awaitConcurrentValidation(validationBarrier);
                    return true;
                })
                .field("name", Person::getName, name -> name.include(shared))
                .rule(person -> {
                    awaitConcurrentValidation(validationBarrier);
                    return true;
                })
                .build();

        assertConcurrentResults(validator, inputs, expectedErrors);
        assertEquals(3 * CONCURRENT_VALIDATIONS_PER_INPUT, guards.get());
        assertEquals(2 * CONCURRENT_VALIDATIONS_PER_INPUT, guardedRules.get());
    }

    // P014: field(name, extractor, rules). Attribute checks are in P011.

    @Test
    void givenMethodReferenceWhenConfiguringFieldThenUsesTypedChildBuilderAndReturnsParentBuilder() {
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        Validator.Builder<Person> returned = parent.field(
                "address",
                Person::getAddress,
                address -> address.rule(value -> value.getStreetName() != null)
        );

        assertSame(parent, returned);
        Validator<Person> validator = returned.rule(person -> person.getName() != null).build();
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleErrorAt(validator.validate(new Person(new Address(null))), "#.address", "rule.unsatisfied");
    }

    @Test
    void givenTypedLambdaExtractorWhenConfiguringFieldThenInfersStringScopeWithoutClassTokenOrCast() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", person -> person.getName(), name -> name.rule(value -> value.length() > 3))
                .build();

        assertTrue(validator.validate(new Person("Augusta", null, 18, Collections.emptyList())).isEmpty());
        assertSingleErrorAt(validator.validate(new Person(new Address("Main Street"))), "#.name", "rule.unsatisfied");
    }

    @Test
    void givenPrimitiveGetterWhenConfiguringGenericFieldThenExposesBoxedValueToTypedRules() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("age", Person::getAge, (Validator.Builder<Integer> age) -> age.rule(value -> value >= 18))
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        Person underage = new Person("Ada", null, 17, Collections.emptyList());
        assertSingleErrorAt(validator.validate(underage), "#.age", "rule.unsatisfied");
    }

    @Test
    void givenSupertypeInputExtractorWhenConfiguringFieldThenValidatesTheExtractedChild() {
        Function<CharSequence, Integer> length = CharSequence::length;
        Validator<String> validator = Validator.builder(String.class)
                .field("length", length, child -> child.rule(value -> value >= 3))
                .build();

        assertTrue(validator.validate("Ada").isEmpty());
        assertSingleErrorAt(validator.validate("Al"), "#.length", "rule.unsatisfied");
    }

    @Test
    void givenSubtypeExtractorResultWhenConfiguringSupertypeChildBuilderThenRetainsTypedRules() {
        Function<String, String> identity = Function.identity();
        Consumer<Validator.Builder<CharSequence>> nonEmpty = child -> child.rule(value -> value.length() > 0);
        Validator<String> validator = Validator.builder(String.class)
                .field("value", identity, nonEmpty)
                .build();

        assertTrue(validator.validate("Ada").isEmpty());
        assertSingleErrorAt(validator.validate(""), "#.value", "rule.unsatisfied");
    }

    @Test
    void givenSupertypeBuilderConsumerWhenConfiguringFieldThenAppliesRulesAtChildNode() {
        Consumer<Validator.Builder<?>> requirePresence = child -> child.notNull("address.required");
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, requirePresence)
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertSingleErrorAt(validator.validate(new Person(null)), "#.address", "address.required");
    }

    @Test
    void givenRootAndSiblingFieldFailuresWhenValidatingThenCollectsAllAtTheirOwnNodes() {
        Validator<Person> validator = Validator.builder(Person.class)
                .rule("person.invalid", person -> false)
                .field("address", Person::getAddress, address -> address.rule("address.invalid", value -> false))
                .field("name", Person::getName, name -> name.rule("name.invalid", value -> false))
                .build();

        assertErrorsAt(
                validator.validate(new Person(new Address("Main Street"))),
                "# [person.invalid]",
                "#.address [address.invalid]",
                "#.name [name.invalid]"
        );
    }

    @Test
    void givenNestedFieldsWhenValidatingThenComposesDeclaredNamesExactlyOnce() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "postalAddress",
                        Person::getAddress,
                        address -> address
                                .field(
                                        "road",
                                        Address::getStreetName,
                                        street -> street
                                                .rule("street.invalid", "Street is invalid", value -> false)
                                )
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.postalAddress.road",
                "street.invalid"
        );
        assertEquals("Street is invalid", error.getMessage());
    }

    @Test
    void givenRepeatedFieldNamesAtDifferentLevelsWhenValidatingThenKeepsEveryStructuralSegment() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "value",
                        Person::getAddress,
                        address -> address
                                .field(
                                        "value",
                                        Address::getStreetName,
                                        street -> street
                                                .field("value", String::length, length -> length.rule(value -> false))
                                )
                )
                .build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.value.value.value",
                "rule.unsatisfied"
        );
    }

    @Test
    void givenMultipleChildRulesAndRepeatedCallsWhenValidatingThenConfiguresOnceAndExtractsOncePerCall() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", person -> {
                    extractions.incrementAndGet();
                    return person.getAddress();
                }, address -> {
                    configurations.incrementAndGet();
                    address.rule(value -> {
                        evaluations.incrementAndGet();
                        return value.getStreetName() != null;
                    }).rule(value -> {
                        evaluations.incrementAndGet();
                        return value.getStreetName().length() >= 3;
                    });
                })
                .build();

        assertEquals(1, configurations.get());
        assertEquals(0, extractions.get());
        assertEquals(0, evaluations.get());

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertEquals(1, extractions.get());
        assertEquals(2, evaluations.get());

        assertSingleErrorAt(validator.validate(new Person(new Address("A"))), "#.address", "rule.unsatisfied");
        assertEquals(1, configurations.get());
        assertEquals(2, extractions.get());
        assertEquals(4, evaluations.get());
    }

    @Test
    void givenMultipleParentBuildsWhenBuildingThenDoesNotRerunFieldConfiguration() {
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                    configurations.incrementAndGet();
                    address.rule("address.invalid", value -> false);
                });

        Validator<Person> first = parent.build();
        Validator<Person> second = parent.build();

        assertEquals(1, configurations.get());
        assertSingleErrorAt(first.validate(new Person(null)), "#.address", "address.invalid");
        assertSingleErrorAt(second.validate(new Person(null)), "#.address", "address.invalid");
        assertEquals(1, configurations.get());
    }

    @Test
    void givenChildBuilderChangesAfterParentBuildWhenValidatingThenEarlierTemplateKeepsSnapshot() {
        AtomicReference<Validator.Builder<Address>> child = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                    child.set(address);
                    address.rule("original", value -> false);
                });
        Validator<Person> validator = parent.build();

        child.get().rule("added.later", value -> false);
        parent.rule("root.added.later", value -> false);

        assertSingleErrorAt(validator.validate(new Person(null)), "#.address", "original");
    }

    @Test
    void givenChildBuilderChangedAfterFieldRegistrationWhenBuildingParentThenIncludesChangesMadeBeforeBuild() {
        AtomicReference<Validator.Builder<Address>> child = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field("address", Person::getAddress, child::set);

        child.get().rule("address.added.before.build", value -> false);

        Validator<Person> validator = parent.build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address",
                "address.added.before.build"
        );
    }

    @Test
    void givenGrandchildBuilderChangedBeforeOuterBuildWhenBuildingParentThenIncludesDeeplyNestedChanges() {
        AtomicReference<Validator.Builder<String>> grandchild = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, grandchild::set)
                );

        grandchild.get().rule("street.added.before.build", value -> false);

        Validator<Person> validator = parent.build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address.streetName",
                "street.added.before.build"
        );
    }

    @Test
    void givenChildBuilderChangesBetweenOuterBuildsWhenValidatingThenEachValidatorKeepsItsOwnSnapshot() {
        AtomicReference<Validator.Builder<Address>> child = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                    child.set(address);
                    address.rule("original", value -> false);
                });

        Validator<Person> first = parent.build();
        child.get().rule("second.build", value -> false);
        Validator<Person> second = parent.build();
        child.get().rule("third.build", value -> false);
        Validator<Person> third = parent.build();
        child.get().rule("unbuilt", value -> false);

        Person person = new Person(new Address("Main Street"));
        assertAll(
                () -> assertErrorsAt(first.validate(person), "#.address [original]"),
                () -> assertErrorsAt(second.validate(person), "#.address [original]", "#.address [second.build]"),
                () -> assertErrorsAt(
                        third.validate(person),
                        "#.address [original]",
                        "#.address [second.build]",
                        "#.address [third.build]"
                )
        );
    }

    @Test
    void givenGrandchildBuilderChangesBetweenOuterBuildsWhenValidatingThenEachValidatorKeepsItsDeepSnapshot() {
        AtomicReference<Validator.Builder<String>> grandchild = new AtomicReference<>();
        Validator.Builder<Person> parent = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> {
                                    grandchild.set(street);
                                    street.rule("original", value -> false);
                                })
                );

        Validator<Person> first = parent.build();
        grandchild.get().rule("second.build", value -> false);
        Validator<Person> second = parent.build();
        grandchild.get().rule("third.build", value -> false);
        Validator<Person> third = parent.build();
        grandchild.get().rule("unbuilt", value -> false);

        Person person = new Person(new Address("Main Street"));
        assertAll(
                () -> assertErrorsAt(first.validate(person), "#.address.streetName [original]"),
                () -> assertErrorsAt(
                        second.validate(person),
                        "#.address.streetName [original]",
                        "#.address.streetName [second.build]"
                ),
                () -> assertErrorsAt(
                        third.validate(person),
                        "#.address.streetName [original]",
                        "#.address.streetName [second.build]",
                        "#.address.streetName [third.build]"
                )
        );
    }

    @Test
    void givenTwoFieldsSharingAnObjectWhenValidatingThenUsesFreshChildBuildersAndDistinctPaths() {
        AtomicReference<Validator.Builder<Address>> billing = new AtomicReference<>();
        AtomicReference<Validator.Builder<Address>> shipping = new AtomicReference<>();
        Address sharedAddress = new Address("Main Street");
        Validator<Person> validator = Validator.builder(Person.class)
                .field("billingAddress", Person::getAddress, address -> {
                    billing.set(address);
                    address.rule("billing.invalid", value -> false);
                })
                .field("shippingAddress", Person::getAddress, address -> {
                    shipping.set(address);
                    address.rule("shipping.invalid", value -> false);
                })
                .build();

        assertNotNull(billing.get());
        assertNotNull(shipping.get());
        assertNotSame(billing.get(), shipping.get());
        assertErrorsAt(
                validator.validate(new Person(sharedAddress)),
                "#.billingAddress [billing.invalid]",
                "#.shippingAddress [shipping.invalid]"
        );
    }

    @Test
    void givenTwoConditionsForSameFieldWhenValidatingThenExtractsForEachAndDoesNotDeduplicateFailures() {
        AtomicInteger extractions = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            extractions.incrementAndGet();
            return person.getAddress();
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", extractor, address -> address.rule("address.invalid", value -> false))
                .field("address", extractor, address -> address.rule("address.invalid", value -> false))
                .build();

        assertErrorsAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address [address.invalid]",
                "#.address [address.invalid]"
        );
        assertEquals(2, extractions.get());
    }

    @Test
    void givenNullParentWhenValidatingThenSkipsFieldOnceWithoutCallingExtractorOrDescendants() {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger descendants = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", person -> {
                    extractions.incrementAndGet();
                    return person.getAddress();
                },
                        address -> address
                                .notNull()
                                .rule(value -> {
                                    descendants.incrementAndGet();
                                    return false;
                                })
                                .field("streetName", value -> {
                                    descendants.incrementAndGet();
                                    return value.getStreetName();
                                }, street -> street.notNull())
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#.address", "validation.skipped");
        assertNonblankMessage(error);
        assertEquals(0, extractions.get());
        assertEquals(0, descendants.get());
    }

    @Test
    void givenNullRootAndTwoFieldsWhenValidatingThenReportsRootPresenceAndOneSkipPerField() {
        Validator<Person> validator = Validator.builder(Person.class)
                .notNull()
                .field("address", Person::getAddress, address -> address.notNull().rule(value -> false))
                .field("name", Person::getName, name -> name.notNull())
                .build();

        assertErrorsAt(
                validator.validate(null),
                "# [notNull]",
                "#.address [validation.skipped]",
                "#.name [validation.skipped]"
        );
    }

    @Test
    void givenNullExtractedValueWhenChildRulesAreNullAwareThenPassesNullIntoEveryPredicate() {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .rule("address.absent", value -> {
                                    evaluations.incrementAndGet();
                                    assertNull(value);
                                    return true;
                                })
                                .rule("address.required", value -> {
                                    evaluations.incrementAndGet();
                                    assertNull(value);
                                    return false;
                                })
                )
                .build();

        assertSingleErrorAt(validator.validate(new Person(null)), "#.address", "address.required");
        assertEquals(2, evaluations.get());
    }

    @Test
    void givenNullExtractedValueWhenUsingAllNotNullAndRuleOverloadsThenReportsMetadataAtFieldNode() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .notNull()
                                .notNull("address.required")
                                .notNull("address.custom", "Address is required")
                                .rule(Objects::nonNull)
                                .rule("address.rule", Objects::nonNull)
                                .rule("address.rule.custom", "Address rule failed", Objects::nonNull)
                )
                .build();

        List<ValidationError> errors = validator.validate(new Person(null));

        assertErrorsAt(
                errors,
                "#.address [notNull]",
                "#.address [address.required]",
                "#.address [address.custom]",
                "#.address [rule.unsatisfied]",
                "#.address [address.rule]",
                "#.address [address.rule.custom]"
        );
        errors.forEach(ValidatorTest::assertNonblankMessage);
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "address.custom".equals(error.getCode())
                                        && "Address is required".equals(error.getMessage())
                        )
        );
        assertTrue(
                errors.stream()
                        .anyMatch(
                                error -> "address.rule.custom".equals(error.getCode())
                                        && "Address rule failed".equals(error.getMessage())
                        )
        );
    }

    @Test
    void givenNullExtractedValueWhenOnlyNullAcceptingRuleIsConfiguredThenAddsNoImplicitPresenceError() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.rule(Objects::isNull))
                .build();

        assertTrue(validator.validate(new Person(null)).isEmpty());
    }

    @Test
    void givenNullAddressWhenValidatingNestedFieldThenReportsAddressPresenceAndOneDescendantSkip() {
        AtomicInteger nestedExtractions = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .notNull()
                                .field("streetName", value -> {
                                    nestedExtractions.incrementAndGet();
                                    return value.getStreetName();
                                }, street -> street.notNull().rule(value -> false))
                )
                .build();

        assertErrorsAt(
                validator.validate(new Person(null)),
                "#.address [notNull]",
                "#.address.streetName [validation.skipped]"
        );
        assertEquals(0, nestedExtractions.get());
    }

    @Test
    void givenPresentAddressWithNullStreetWhenValidatingThenRunsStreetRulesAtNestedNode() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .notNull()
                                .field("streetName", Address::getStreetName, street -> street.notNull())
                )
                .build();

        assertSingleErrorAt(validator.validate(new Person(new Address(null))), "#.address.streetName", "notNull");
    }

    @Test
    void givenNullExtractedValueWhenChildPredicateDereferencesItThenRecordsExecutionFailureAtField() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.rule(value -> value.getStreetName() != null))
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(null)),
                "#.address",
                "validation.executionFailed"
        );
        assertTrue(error.getMessage().contains(NullPointerException.class.getName()));
    }

    @Test
    void givenThrowingExtractorWhenValidatingThenReportsOnceAndContinuesIndependentRules() {
        AtomicInteger extractions = new AtomicInteger();
        AtomicInteger descendants = new AtomicInteger();
        AtomicInteger independentRules = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            extractions.incrementAndGet();
            throw new IllegalStateException("address lookup failed");
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        extractor,
                        address -> address
                                .notNull()
                                .rule(value -> {
                                    descendants.incrementAndGet();
                                    return false;
                                })
                                .field("streetName", value -> {
                                    descendants.incrementAndGet();
                                    return value.getStreetName();
                                }, street -> street.notNull())
                )
                .field("name", Person::getName, name -> name.rule("name.invalid", value -> {
                    independentRules.incrementAndGet();
                    return false;
                }))
                .rule("person.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(new Person(null));

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "#.name [name.invalid]",
                "# [person.invalid]"
        );
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing extractor failure"));
        assertTrue(executionError.getMessage().contains(IllegalStateException.class.getName()));
        assertTrue(executionError.getMessage().contains("address lookup failed"));
        assertEquals(1, extractions.get());
        assertEquals(0, descendants.get());
        assertEquals(2, independentRules.get());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "address lookup failed" })
    void givenAnonymousExtractorExceptionWhenValidatingThenReportsBinaryClassNameAtFieldAndBlocksOnlyItsDescendants(
            String message
    ) {
        RuntimeException failure = new RuntimeException(message) {
            private static final long serialVersionUID = 1L;
        };
        AtomicInteger descendants = new AtomicInteger();
        AtomicInteger independentRules = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            throw failure;
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", extractor, address -> address.rule(value -> {
                    descendants.incrementAndGet();
                    return false;
                }))
                .rule("person.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(new Person(null)));

        assertErrorsAt(errors, "#.address [validation.executionFailed]", "# [person.invalid]");
        assertEquals(0, descendants.get());
        assertEquals(1, independentRules.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing extractor failure"));
        assertExceptionDetails(executionError, failure.getClass(), message);
    }

    @Test
    void givenExtractorExceptionWithThrowingMessageWhenValidatingThenReportsBinaryClassNameAndContinuesIndependentRules() {
        AtomicInteger independentRules = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            throw new ThrowingMessageException();
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", extractor, address -> address.notNull())
                .rule("person.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(new Person(null)));

        assertErrorsAt(errors, "#.address [validation.executionFailed]", "# [person.invalid]");
        assertEquals(1, independentRules.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing extractor failure"));
        assertExceptionDetails(executionError, ThrowingMessageException.class, null);
    }

    @Test
    void givenThrowingNestedExtractorWhenValidatingThenReportsExecutionFailureAtNestedField() {
        AtomicInteger descendants = new AtomicInteger();
        Function<Address, String> extractor = address -> {
            throw new IllegalArgumentException("street lookup failed");
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", extractor, street -> street.rule(value -> {
                                    descendants.incrementAndGet();
                                    return false;
                                }))
                                .rule("address.invalid", value -> false)
                )
                .rule("person.invalid", person -> false)
                .build();

        assertErrorsAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address.streetName [validation.executionFailed]",
                "#.address [address.invalid]",
                "# [person.invalid]"
        );
        assertEquals(0, descendants.get());
    }

    @Test
    void givenThrowingChildPredicateWhenValidatingThenContinuesOtherChildAndRootRules() {
        AtomicInteger nestedEvaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .rule(value -> {
                                    throw new IllegalStateException("child rule failed");
                                })
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street.rule("street.invalid", value -> {
                                            nestedEvaluations.incrementAndGet();
                                            return false;
                                        })
                                )
                )
                .rule("person.invalid", person -> false)
                .build();

        List<ValidationError> errors = validator.validate(new Person(new Address("Main Street")));

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "#.address.streetName [street.invalid]",
                "# [person.invalid]"
        );
        assertEquals(1, nestedEvaluations.get());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "child rule failed" })
    void givenAnonymousChildPredicateExceptionWhenValidatingThenReportsBinaryClassNameAtChildAndContinuesIndependentRules(
            String message
    ) {
        RuntimeException failure = new RuntimeException(message) {
            private static final long serialVersionUID = 1L;
        };
        AtomicInteger independentRules = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .rule(value -> {
                                    throw failure;
                                })
                                .rule("address.invalid", value -> {
                                    independentRules.incrementAndGet();
                                    return false;
                                })
                )
                .rule("person.invalid", person -> {
                    independentRules.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(
                () -> validator.validate(new Person(new Address("Main Street")))
        );

        assertErrorsAt(
                errors,
                "#.address [validation.executionFailed]",
                "#.address [address.invalid]",
                "# [person.invalid]"
        );
        assertEquals(2, independentRules.get());
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing child execution failure"));
        assertExceptionDetails(executionError, failure.getClass(), message);
    }

    @Test
    void givenExtractorThrowsJvmErrorWhenValidatingThenPropagatesSameError() {
        AssertionError failure = new AssertionError("fatal extractor failure");
        Function<Person, Address> extractor = person -> {
            throw failure;
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", extractor, address -> address.notNull())
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(new Person(null))));
    }

    @Test
    void givenChildPredicateThrowsJvmErrorWhenValidatingThenPropagatesSameError() {
        AssertionError failure = new AssertionError("fatal child failure");
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> address.rule(value -> {
                    throw failure;
                }))
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(new Person(null))));
    }

    @Test
    void givenEmptyChildTemplateWhenParentExistsThenAcceptsPresentOrNullExtractedValue() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                })
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertTrue(validator.validate(new Person(null)).isEmpty());
    }

    @Test
    void givenEmptyChildTemplateWhenParentIsNullThenStillReportsBlockedExtraction() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", Person::getAddress, address -> {
                })
                .build();

        assertSingleErrorAt(validator.validate(null), "#.address", "validation.skipped");
    }

    @Test
    void givenWholeCollectionFieldWhenValidatingThenRulesReceiveTheCollectionAtOneNode() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "aliases",
                        Person::getAliases,
                        (Validator.Builder<List<String>> aliases) -> aliases
                                .rule("aliases.minimum", "At least two aliases", values -> values.size() >= 2)
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(null)),
                "#.aliases",
                "aliases.minimum"
        );
        assertEquals("At least two aliases", error.getMessage());
        Person twoAliases = new Person("Ada", null, 18, Arrays.asList("Ada", "Augusta"));
        assertTrue(validator.validate(twoAliases).isEmpty());
    }

    @Test
    void givenRepeatedNestedValidationWhenInputsChangeThenResultsRemainImmutableAndCallLocal() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> street.notNull())
                )
                .build();

        List<ValidationError> first = validator.validate(new Person(new Address(null)));
        List<ValidationError> second = validator.validate(new Person(new Address("Main Street")));
        List<ValidationError> third = validator.validate(new Person(new Address(null)));

        assertSingleErrorAt(first, "#.address.streetName", "notNull");
        assertTrue(second.isEmpty());
        assertSingleErrorAt(third, "#.address.streetName", "notNull");
        assertNotSame(first, third);
        assertThrows(UnsupportedOperationException.class, () -> first.add(first.get(0)));
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, () -> second.add(first.get(0)));
    }

    @Test
    void givenNullOrBlankFieldNameWhenConfiguringFieldThenRejectsConfiguration() {
        for (String name : new String[] { null, "", "   ", "\t\r\n" }) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class)
                            .field(name, Person::getAddress, address -> address.notNull())
                            .build()
            );
        }
    }

    @Test
    void givenBlankFieldNameWhenConfiguringFieldThenRejectsConfigurationWithoutInvokingRulesCallback() {
        for (String name : new String[] { "", "   ", "\t\r\n" }) {
            AtomicInteger configurations = new AtomicInteger();
            Validator.Builder<Person> parent = Validator.builder(Person.class);

            assertThrows(
                    RuntimeException.class,
                    () -> parent.field(name, Person::getAddress, address -> {
                        configurations.incrementAndGet();
                        address.notNull();
                    })
            );

            assertEquals(0, configurations.get(), "Rules callback must not run for a blank field name");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "\u2003", "\u3000", "\t \u2003\u3000\r\n" })
    void givenUnicodeWhitespaceOnlyFieldNameWhenConfiguringFieldThenRejectsConfigurationWithoutInvokingRulesCallback(
            String name
    ) {
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        assertThrows(
                RuntimeException.class,
                () -> parent.field(name, Person::getAddress, address -> {
                    configurations.incrementAndGet();
                    address.notNull();
                })
        );

        assertEquals(0, configurations.get(), "Rules callback must not run for a Unicode whitespace-only field name");
    }

    @ParameterizedTest
    @ValueSource(strings = { " postalAddress ", "\u2003postalAddress\u3000", "postal address" })
    void givenNonblankFieldNameContainingWhitespaceWhenValidatingThenPreservesDeclaredNameInPath(String name) {
        AtomicInteger configurations = new AtomicInteger();
        Validator<Person> validator = assertDoesNotThrow(
                () -> Validator.builder(Person.class)
                        .field(name, Person::getAddress, address -> {
                            configurations.incrementAndGet();
                            address.notNull("address.required");
                        })
                        .build()
        );

        assertEquals(1, configurations.get());
        assertSingleErrorAt(validator.validate(new Person(null)), "#." + name, "address.required");
    }

    @Test
    void givenReservedPathCharactersInFieldNameWhenConfiguringFieldThenRejectsConfiguration() {
        for (
            String name : new String[] { "address.street", "address[0]", "address]", "#address", ".", "[", "]", "#" }
        ) {
            assertThrows(
                    RuntimeException.class,
                    () -> Validator.builder(Person.class)
                            .field(name, Person::getAddress, address -> address.notNull())
                            .build()
            );
        }
    }

    @Test
    void givenNullExtractorWhenConfiguringFieldThenRejectsConfiguration() {
        Function<Person, Address> extractor = null;

        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).field("address", extractor, address -> address.notNull()).build()
        );
    }

    @Test
    void givenNullExtractorWhenConfiguringFieldThenRejectsConfigurationWithoutInvokingRulesCallback() {
        Function<Person, Address> extractor = null;
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        assertThrows(
                RuntimeException.class,
                () -> parent.field("address", extractor, address -> {
                    configurations.incrementAndGet();
                    address.notNull();
                })
        );

        assertEquals(0, configurations.get(), "Rules callback must not run for a null extractor");
    }

    @Test
    void givenNullRulesCallbackWhenConfiguringFieldThenRejectsConfiguration() {
        Consumer<Validator.Builder<Address>> rules = null;

        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class).field("address", Person::getAddress, rules).build()
        );
    }

    @Test
    void givenInvalidChildRuleWhenConfiguringFieldThenRejectsTemplateConfiguration() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(Person.class)
                        .field("address", Person::getAddress, address -> address.rule("", value -> true))
        );
    }

    @Test
    void givenThrowingRulesCallbackWhenConfiguringFieldThenPropagatesSameConfigurationFailure() {
        IllegalStateException failure = new IllegalStateException("invalid child configuration");
        Validator.Builder<Person> parent = Validator.builder(Person.class);

        assertSame(
                failure,
                assertThrows(IllegalStateException.class, () -> parent.field("address", Person::getAddress, address -> {
                    throw failure;
                }))
        );
    }

    // P015: custom(callback). ErrorSink reporting and derived targets are
    // introduced in P016-P021; these tests use only the sink's identity.

    @Test
    void givenTypedCustomCallbackWhenRegisteringThenReturnsTheSameBuilderAndPreservesParentChaining() {
        Validator.Builder<Person> builder = Validator.builder(Person.class);
        AtomicReference<Person> observedValue = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> observedSink = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();

        Validator.Builder<Person> returned = builder.custom((person, errors) -> {
            observedValue.set(person);
            observedSink.set(errors);
            calls.incrementAndGet();
        });

        assertSame(builder, returned);
        Validator<Person> validator = returned
                .field("name", Person::getName, name -> name.notNull())
                .build();
        Person person = new Person(new Address("Main Street"));
        assertTrue(validator.validate(person).isEmpty());
        assertEquals(1, calls.get());
        assertSame(person, observedValue.get());
        assertNotNull(observedSink.get());
    }

    @Test
    void givenCustomCallbackWhenRegisteringAndBuildingRepeatedlyThenExecutesOnlyDuringEachValidation() {
        AtomicInteger calls = new AtomicInteger();
        Validator.Builder<String> builder = Validator.builder(String.class);

        builder.custom((value, errors) -> calls.incrementAndGet());
        assertEquals(0, calls.get());
        Validator<String> first = builder.build();
        Validator<String> second = builder.build();
        assertEquals(0, calls.get());

        assertTrue(first.validate("Ada").isEmpty());
        assertEquals(1, calls.get());
        assertTrue(second.validate("Ada").isEmpty());
        assertEquals(2, calls.get());
        assertTrue(first.validate("Ada").isEmpty());
        assertEquals(3, calls.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullCustomCallbackWhenRegisteringAtRootOrFieldThenRejectsConfiguration(boolean fieldScope) {
        assertThrows(RuntimeException.class, () -> {
            if (fieldScope) {
                Validator.builder(Person.class).field("name", Person::getName, name -> name.custom(null));
            } else {
                Validator.builder(String.class).custom(null);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullCurrentNodeWhenExecutingCustomAtRootOrFieldThenPassesNullAndANonNullSink(boolean fieldScope) {
        AtomicReference<String> observedValue = new AtomicReference<>("not visited");
        AtomicReference<Validator.ErrorSink> observedSink = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    observedValue.set(value);
                    observedSink.set(errors);
                    calls.incrementAndGet();
                })
                .build();

        assertTrue(validateAtRootOrNameField(validator, fieldScope, null).isEmpty());

        assertEquals(1, calls.get());
        assertNull(observedValue.get());
        assertNotNull(observedSink.get());
    }

    @Test
    void givenNestedCustomCallbacksWhenValidatingThenReceivesTheExtractedValuesWithTheirDeclaredTypes() {
        AtomicReference<Address> observedAddress = new AtomicReference<>();
        AtomicReference<String> observedStreet = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        Address address = new Address("Main Street");
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        rules -> rules
                                .custom((value, errors) -> {
                                    observedAddress.set(value);
                                    calls.incrementAndGet();
                                })
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street
                                                .custom((value, errors) -> {
                                                    observedStreet.set(value);
                                                    calls.incrementAndGet();
                                                })
                                )
                )
                .build();

        assertTrue(validator.validate(new Person(address)).isEmpty());

        assertEquals(2, calls.get());
        assertSame(address, observedAddress.get());
        assertSame(address.getStreetName(), observedStreet.get());
    }

    @Test
    void givenGenericCollectionFieldWhenExecutingCustomThenReceivesTheEntireTypedCollection() {
        List<String> aliases = Arrays.asList("Ada", "Augusta");
        AtomicReference<List<String>> observed = new AtomicReference<>();
        AtomicInteger totalLength = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("aliases", Person::getAliases, rules -> rules.custom((values, errors) -> {
                    observed.set(values);
                    totalLength.set(values.get(0).length() + values.get(1).length());
                }))
                .build();

        assertTrue(validator.validate(new Person("Ada", null, 18, aliases)).isEmpty());

        assertSame(aliases, observed.get());
        assertEquals(10, totalLength.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenMissingParentWhenCustomIsInsideABlockedFieldThenSkipsTheFieldAndRunsIndependentCustom(
            boolean nullRoot
    ) {
        AtomicInteger blockedCalls = new AtomicInteger();
        AtomicInteger independentCalls = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street
                                                .custom((value, errors) -> blockedCalls.incrementAndGet())
                                )
                )
                .custom((value, errors) -> independentCalls.incrementAndGet())
                .build();

        assertSingleErrorAt(
                validator.validate(nullRoot ? null : new Person(null)),
                nullRoot ? "#.address" : "#.address.streetName",
                "validation.skipped"
        );
        assertEquals(0, blockedCalls.get());
        assertEquals(1, independentCalls.get());
    }

    @Test
    void givenFalseGuardOnNullWhenValidatingThenDoesNotRunGuardedCustomOrReportItsPotentialFailure() {
        AtomicInteger guardedCalls = new AtomicInteger();
        AtomicInteger independentCalls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> value != null, rules -> rules.custom((value, errors) -> {
                    guardedCalls.incrementAndGet();
                    throw new IllegalStateException("must not run");
                }))
                .custom((value, errors) -> independentCalls.incrementAndGet())
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(0, guardedCalls.get());
        assertEquals(1, independentCalls.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenTrueGuardWhenCustomIsAtRootOrFieldThenRunsAtTheCurrentNodeWithoutAddingAPathSegment(
            boolean fieldScope
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> true, rules -> rules.custom((value, errors) -> {
                    calls.incrementAndGet();
                    throw new IllegalStateException("guarded custom failed");
                }))
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, null),
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );
        assertEquals(1, calls.get());
        assertExceptionDetails(error, IllegalStateException.class, "guarded custom failed");
    }

    @Test
    void givenThrowingGuardWhenValidatingThenBlocksItsCustomCallbackAndRunsIndependentCustom() {
        AtomicInteger blockedCalls = new AtomicInteger();
        AtomicInteger independentCalls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> {
                    throw new IllegalStateException("guard failed");
                }, rules -> rules.custom((value, errors) -> blockedCalls.incrementAndGet()))
                .custom((value, errors) -> independentCalls.incrementAndGet())
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "validation.executionFailed");

        assertExceptionDetails(error, IllegalStateException.class, "guard failed");
        assertEquals(0, blockedCalls.get());
        assertEquals(1, independentCalls.get());
    }

    @Test
    void givenThrowingExtractorWhenValidatingThenBlocksItsCustomCallbackAndRunsIndependentCustom() {
        AtomicInteger blockedCalls = new AtomicInteger();
        AtomicInteger independentCalls = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            throw new IllegalStateException("extractor failed");
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        extractor,
                        address -> address
                                .custom((value, errors) -> blockedCalls.incrementAndGet())
                )
                .custom((value, errors) -> independentCalls.incrementAndGet())
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person()),
                "#.address",
                "validation.executionFailed"
        );

        assertExceptionDetails(error, IllegalStateException.class, "extractor failed");
        assertEquals(0, blockedCalls.get());
        assertEquals(1, independentCalls.get());
    }

    @Test
    void givenFailingPresenceAndPredicateRulesWhenValidatingNullThenStillExecutesCustomWithoutAnAutomaticError() {
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .notNull()
                .custom((value, errors) -> calls.incrementAndGet())
                .rule("text.invalid", value -> false)
                .build();

        assertErrorsAt(validator.validate(null), "# [notNull]", "# [text.invalid]");
        assertEquals(1, calls.get());
    }

    @Test
    void givenIndependentThrowingCustomCallbacksAndRulesWhenValidatingThenCollectsEveryFailureWithoutFailFast() {
        AtomicInteger customCalls = new AtomicInteger();
        AtomicInteger ruleCalls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .rule("first.invalid", value -> {
                    ruleCalls.incrementAndGet();
                    return false;
                })
                .custom((value, errors) -> {
                    customCalls.incrementAndGet();
                    throw new IllegalStateException("first custom failed");
                })
                .custom((value, errors) -> {
                    customCalls.incrementAndGet();
                    throw new IllegalArgumentException("second custom failed");
                })
                .rule("last.invalid", value -> {
                    ruleCalls.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(
                errors,
                "# [first.invalid]",
                "# [last.invalid]",
                "# [validation.executionFailed]",
                "# [validation.executionFailed]"
        );
        assertEquals(2, customCalls.get());
        assertEquals(2, ruleCalls.get());
        assertTrue(errors.stream().anyMatch(error -> error.getMessage().contains("first custom failed")));
        assertTrue(errors.stream().anyMatch(error -> error.getMessage().contains("second custom failed")));
    }

    @Test
    void givenTheSameFailingCustomCallbackRegisteredTwiceWhenValidatingThenKeepsBothErrorsAndUsesDistinctSinks() {
        List<Validator.ErrorSink> sinks = new ArrayList<>();
        BiConsumer<String, Validator.ErrorSink> callback = (value, errors) -> {
            sinks.add(errors);
            throw new IllegalStateException("shared custom failed");
        };
        Validator<String> validator = Validator.builder(String.class).custom(callback).custom(callback).build();

        List<ValidationError> errors = validator.validate("Ada");

        assertErrorsAt(errors, "# [validation.executionFailed]", "# [validation.executionFailed]");
        assertEquals(2, sinks.size());
        assertDistinctCustomSinks(sinks);
        errors.forEach(error -> assertExceptionDetails(error, IllegalStateException.class, "shared custom failed"));
    }

    @ParameterizedTest
    @CsvSource(value = { "false,<null>", "false,custom failed", "true,<null>",
            "true,custom failed" }, nullValues = "<null>")
    void givenCustomThrowingRuntimeExceptionWhenValidatingAtRootOrFieldThenReportsOneExecutionErrorWithBinaryClassName(
            boolean fieldScope,
            String message
    ) {
        IllegalStateException failure = new IllegalStateException(message);
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    calls.incrementAndGet();
                    throw failure;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(
                () -> validateAtRootOrNameField(validator, fieldScope, "Ada")
        );

        ValidationError error = assertSingleErrorAt(
                errors,
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );
        assertEquals(1, calls.get());
        assertExceptionDetails(error, failure.getClass(), message);
        assertImmutableAttributes(error);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCustomThrowingAnonymousExceptionWhenValidatingThenPreservesItsNonEmptyBinaryClassName(
            boolean fieldScope
    ) {
        RuntimeException failure = new RuntimeException("anonymous custom failed") {
            private static final long serialVersionUID = 1L;
        };
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    throw failure;
                })
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, fieldScope, "Ada"),
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );

        assertExceptionDetails(error, failure.getClass(), failure.getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCustomExceptionWhoseMessageAccessorThrowsWhenValidatingThenStillRecordsTheOriginalExecutionFailure(
            boolean fieldScope
    ) {
        ThrowingMessageException failure = new ThrowingMessageException();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    throw failure;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(
                () -> validateAtRootOrNameField(validator, fieldScope, "Ada")
        );

        ValidationError error = assertSingleErrorAt(
                errors,
                fieldScope ? "#.name" : "#",
                "validation.executionFailed"
        );
        assertExceptionDetails(error, failure.getClass(), null);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCustomThrowingJvmErrorWhenValidatingAtRootOrFieldThenPropagatesTheSameError(boolean fieldScope) {
        AssertionError failure = new AssertionError("custom JVM error");
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    throw failure;
                })
                .build();

        assertSame(
                failure,
                assertThrows(
                        AssertionError.class,
                        () -> validateAtRootOrNameField(validator, fieldScope, "Ada")
                )
        );
    }

    @Test
    void givenSharedCustomValidatorWhenIncludedAtDifferentPathsThenRebasesEachExecutionErrorAndKeepsItReusable() {
        List<Validator.ErrorSink> sinks = new ArrayList<>();
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    sinks.add(errors);
                    throw new IllegalStateException("shared custom failed");
                })
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .field("alias", Person::getName, alias -> alias.onlyIf(value -> true, rules -> rules.include(shared)))
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> street.include(shared))
                )
                .build();

        List<ValidationError> parentErrors = parent.validate(new Person(new Address("Main Street")));
        List<ValidationError> sharedErrors = shared.validate(null);

        assertErrorsAt(
                parentErrors,
                "#.name [validation.executionFailed]",
                "#.alias [validation.executionFailed]",
                "#.address.streetName [validation.executionFailed]"
        );
        assertSingleErrorAt(sharedErrors, "#", "validation.executionFailed");
        assertEquals(4, sinks.size());
        assertDistinctCustomSinks(sinks);
        parentErrors
                .forEach(error -> assertExceptionDetails(error, IllegalStateException.class, "shared custom failed"));
        assertErrorsAt(
                parentErrors,
                "#.name [validation.executionFailed]",
                "#.alias [validation.executionFailed]",
                "#.address.streetName [validation.executionFailed]"
        );
    }

    @Test
    void givenRepeatedCustomValidationCallsWhenInputsChangeThenCreatesAFreshNonNullSinkForEveryInvocation() {
        List<String> observedValues = new ArrayList<>();
        List<Validator.ErrorSink> sinks = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    observedValues.add(value);
                    sinks.add(errors);
                })
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertTrue(validator.validate("Ada").isEmpty());
        assertTrue(validator.validate(null).isEmpty());

        assertEquals(Arrays.asList(null, "Ada", null), observedValues);
        assertEquals(3, sinks.size());
        assertDistinctCustomSinks(sinks);
    }

    @Test
    void givenCustomCallbacksAtRootAndSiblingFieldsWhenValidatingThenEachInvocationReceivesItsOwnSink() {
        List<Validator.ErrorSink> sinks = new ArrayList<>();
        BiConsumer<Object, Validator.ErrorSink> callback = (value, errors) -> sinks.add(errors);
        Validator<Person> validator = Validator.builder(Person.class)
                .custom(callback)
                .field("name", Person::getName, name -> name.custom(callback))
                .field("alias", Person::getName, alias -> alias.custom(callback))
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());

        assertEquals(3, sinks.size());
        assertDistinctCustomSinks(sinks);
    }

    @Test
    void givenCustomAddedAfterBuildWhenValidatingEarlierAndLaterTemplatesThenKeepsTheirConditionSnapshotsIndependent() {
        AtomicInteger originalCalls = new AtomicInteger();
        AtomicInteger addedCalls = new AtomicInteger();
        Validator.Builder<String> builder = Validator.builder(String.class)
                .custom((value, errors) -> originalCalls.incrementAndGet());
        Validator<String> first = builder.build();
        builder.custom((value, errors) -> {
            addedCalls.incrementAndGet();
            throw new IllegalStateException("added custom failed");
        });
        Validator<String> second = builder.build();

        assertTrue(first.validate("Ada").isEmpty());
        assertSingleErrorAt(second.validate("Ada"), "#", "validation.executionFailed");
        assertTrue(first.validate(null).isEmpty());

        assertEquals(3, originalCalls.get());
        assertEquals(1, addedCalls.get());
    }

    @Test
    void givenCustomAddedToRetainedChildBeforeOuterBuildWhenValidatingThenIncludesItInTheChildSnapshot() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        Validator.Builder<Person> builder = Validator.builder(Person.class)
                .field("name", Person::getName, retained::set);
        retained.get().custom((value, errors) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("late custom failed");
        });

        Validator<Person> validator = builder.build();

        assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.name",
                "validation.executionFailed"
        );
        assertEquals(1, calls.get());
    }

    @Test
    void givenCustomAddedToRetainedGuardAfterBuildWhenValidatingThenChangesOnlyTheLaterOuterSnapshot() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        Validator.Builder<String> builder = Validator.builder(String.class).onlyIf(value -> true, retained::set);
        Validator<String> first = builder.build();
        retained.get().custom((value, errors) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("late guarded custom failed");
        });
        Validator<String> second = builder.build();

        assertTrue(first.validate(null).isEmpty());
        assertSingleErrorAt(second.validate(null), "#", "validation.executionFailed");
        assertTrue(first.validate(null).isEmpty());
        assertEquals(1, calls.get());
    }

    @Test
    void givenFailingThenPassingCustomInputsWhenReusingValidatorThenKeepsAllReturnedResultsIndependentAndImmutable() {
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    calls.incrementAndGet();
                    if (value == null) {
                        throw new IllegalStateException("text missing");
                    }
                })
                .build();

        List<ValidationError> first = validator.validate(null);
        List<ValidationError> second = validator.validate("Ada");
        List<ValidationError> third = validator.validate(null);

        assertSingleErrorAt(first, "#", "validation.executionFailed");
        assertTrue(second.isEmpty());
        assertSingleErrorAt(third, "#", "validation.executionFailed");
        assertEquals(3, calls.get());
        ValidationError extra = new ValidationError("#", "unexpected", "Unexpected error");
        assertThrows(UnsupportedOperationException.class, () -> first.add(extra));
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, () -> second.add(extra));
        assertThrows(UnsupportedOperationException.class, () -> third.set(0, extra));
        assertImmutableAttributes(first.get(0));
        assertImmutableAttributes(third.get(0));
        assertExceptionDetails(first.get(0), IllegalStateException.class, "text missing");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCallbackConsumingObjectForBothParametersWhenUsedAtRootOrFieldThenReceivesTheTypedValueAndSink(
            boolean fieldScope
    ) {
        AtomicReference<Object> observedValue = new AtomicReference<>();
        AtomicReference<Object> observedSink = new AtomicReference<>();
        BiConsumer<Object, Object> callback = (value, errors) -> {
            observedValue.set(value);
            observedSink.set(errors);
        };
        Validator<String> validator = Validator.builder(String.class).custom(callback).build();

        assertTrue(validateAtRootOrNameField(validator, fieldScope, "Ada").isEmpty());

        assertEquals("Ada", observedValue.get());
        assertTrue(observedSink.get() instanceof Validator.ErrorSink);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCallbackConsumingCharSequenceWhenUsedInAStringScopeThenAcceptsTheSupertypeWithoutCasts(
            boolean fieldScope
    ) {
        AtomicReference<CharSequence> observed = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> observedSink = new AtomicReference<>();
        BiConsumer<CharSequence, Validator.ErrorSink> callback = (value, errors) -> {
            observed.set(value);
            observedSink.set(errors);
        };
        Validator<String> validator = Validator.builder(String.class).custom(callback).build();

        assertTrue(validateAtRootOrNameField(validator, fieldScope, "Ada").isEmpty());

        assertEquals("Ada", observed.get());
        assertNotNull(observedSink.get());
    }

    @Test
    void givenWildcardTypedCustomCallbackWhenBuildingThenPreservesTypedChainingAndExecutesTheCallback() {
        AtomicInteger calls = new AtomicInteger();
        BiConsumer<Object, Object> broaderCallback = (value, errors) -> calls.incrementAndGet();
        BiConsumer<? super String, ? super Validator.ErrorSink> callback = broaderCallback;
        Validator<String> validator = Validator.builder(String.class)
                .custom(callback)
                .rule(value -> value.length() > 0)
                .build();

        assertTrue(validator.validate("Ada").isEmpty());
        assertEquals(1, calls.get());
    }

    @Test
    void givenSharedCustomValidatorWhenValidatingConcurrentlyThenKeepsSinksAndErrorResultsIsolated() throws Exception {
        List<String> inputs = Arrays.asList(null, "", "Ada", "Augusta");
        String[][] expectedErrors = {
                { "# [validation.executionFailed]" },
                { "# [validation.executionFailed]" },
                {},
                {}
        };
        List<Validator.ErrorSink> sinks = Collections.synchronizedList(new ArrayList<>());
        CyclicBarrier barrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    sinks.add(errors);
                    awaitConcurrentValidation(barrier);
                    if (value == null || value.isEmpty()) {
                        throw new IllegalStateException("text missing");
                    }
                })
                .build();
        Validator<String> validator = Validator.builder(String.class).include(shared).build();

        assertConcurrentResults(validator, inputs, expectedErrors);

        assertEquals(inputs.size() * CONCURRENT_VALIDATIONS_PER_INPUT, sinks.size());
        assertDistinctCustomSinks(sinks);
    }

    // P016: ErrorSink.add(). Metadata overloads and derived field/index targets
    // remain in P017-P021. A retained sink expires when its callback finishes.

    @Test
    void whenInspectingErrorSinkThenExposesAFinalPublicHelperWithOnlyPrivateConstruction() {
        Class<?> sink = Validator.ErrorSink.class;
        assertTrue(Modifier.isPublic(sink.getModifiers()));
        assertTrue(Modifier.isStatic(sink.getModifiers()));
        assertTrue(Modifier.isFinal(sink.getModifiers()));
        assertSame(Validator.class, sink.getEnclosingClass());
        assertEquals(0, sink.getConstructors().length);
        Arrays.stream(sink.getDeclaredConstructors())
                .filter(constructor -> !constructor.isSynthetic())
                .forEach(constructor -> assertTrue(Modifier.isPrivate(constructor.getModifiers())));
    }

    @Test
    void whenInspectingErrorSinkThenExposesAPublicNoArgumentAddMethod() throws NoSuchMethodException {
        assertNotNull(Validator.ErrorSink.class.getMethod("add"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "Ada" })
    void givenOneAddCallWhenValidatingANullOrPresentRootThenReportsOneGenericErrorAtRoot(String value) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((current, errors) -> errors.add())
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(value), "#", "rule.unsatisfied");

        assertDefaultCustomError(error, "#");
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCustomThatMayCallAddWhenValidatingThenReportsOnlyExplicitlyAddedErrors(boolean report) {
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    calls.incrementAndGet();
                    if (report) {
                        errors.add();
                    }
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(1, calls.get());
        if (report) {
            assertDefaultCustomError(assertSingleErrorAt(errors, "#", "rule.unsatisfied"), "#");
        } else {
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void givenRootCustomInspectingMultipleFieldsWhenItAddsAnErrorThenReportsAtTheCurrentObjectNode() {
        Validator<Person> validator = Validator.builder(Person.class)
                .custom((person, errors) -> {
                    if (person.getName() == null && person.getAddress() != null) {
                        errors.add();
                    }
                })
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(null, new Address("Main Street"), 18, Collections.emptyList())),
                "#",
                "rule.unsatisfied"
        );

        assertDefaultCustomError(error, "#");
        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNullRootOrExtractedValueWhenCustomAddsThenReportsOnlyAtReachedNodesAndSkipsBlockedDescendants(
            boolean nullRoot
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .custom((value, errors) -> errors.add())
                .field("name", Person::getName, name -> name.custom((value, errors) -> {
                    calls.incrementAndGet();
                    errors.add();
                }))
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .custom((value, errors) -> {
                                    calls.incrementAndGet();
                                    errors.add();
                                })
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street.custom((value, errors) -> {
                                            calls.incrementAndGet();
                                            errors.add();
                                        })
                                )
                )
                .build();

        List<ValidationError> errors = validator.validate(nullRoot ? null : new Person());

        if (nullRoot) {
            assertErrorsAt(
                    errors,
                    "# [rule.unsatisfied]",
                    "#.name [validation.skipped]",
                    "#.address [validation.skipped]"
            );
            assertEquals(0, calls.get());
        } else {
            assertErrorsAt(
                    errors,
                    "# [rule.unsatisfied]",
                    "#.name [rule.unsatisfied]",
                    "#.address [rule.unsatisfied]",
                    "#.address.streetName [validation.skipped]"
            );
            assertEquals(2, calls.get());
        }
        errors.stream()
                .filter(error -> "rule.unsatisfied".equals(error.getCode()))
                .forEach(error -> assertDefaultCustomError(error, error.getPath()));
    }

    @Test
    void givenNestedFieldCustomWhenItAddsThenUsesTheCompleteTraversalPathExactlyOnce() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street.custom((value, errors) -> errors.add())
                                )
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#.address.streetName",
                "rule.unsatisfied"
        );

        assertDefaultCustomError(error, "#.address.streetName");
    }

    @ParameterizedTest
    @ValueSource(strings = { "name", " name ", "postal address" })
    void givenNamedFieldWhenCustomAddsThenPreservesTheExactFieldNameInTheErrorPath(String name) {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(name, Person::getName, value -> value.custom((current, errors) -> errors.add()))
                .build();

        assertDefaultCustomError(
                assertSingleErrorAt(validator.validate(new Person()), "#." + name, "rule.unsatisfied"),
                "#." + name
        );
    }

    @Test
    void givenCollectionExtractedAsOneFieldWhenCustomAddsForSeveralMembersThenReportsEveryErrorAtTheCollectionNode() {
        Validator<Person> validator = Validator.builder(Person.class)
                .field("aliases", Person::getAliases, aliases -> aliases.custom((values, errors) -> {
                    for (String value : values) {
                        if (value == null) {
                            errors.add();
                        }
                    }
                }))
                .build();

        List<ValidationError> errors = validator.validate(
                new Person("Ada", null, 18, Arrays.asList(null, "Ada", null))
        );

        assertErrorsAt(errors, "#.aliases [rule.unsatisfied]", "#.aliases [rule.unsatisfied]");
        errors.forEach(error -> assertDefaultCustomError(error, "#.aliases"));
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 2, 3 })
    void givenRepeatedAddCallsInOneCallbackWhenValidatingThenKeepsEveryGenericErrorWithoutDeduplication(int count) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    for (int i = 0; i < count; i++) {
                        errors.add();
                    }
                })
                .build();

        List<ValidationError> errors = validator.validate("Ada");

        assertEquals(count, errors.size());
        errors.forEach(error -> assertDefaultCustomError(error, "#"));
        assertTrue(errors.stream().allMatch(error -> errors.get(0).getMessage().equals(error.getMessage())));
    }

    @Test
    void givenTheSameReportingCallbackRegisteredTwiceWhenValidatingThenRetainsBothErrors() {
        BiConsumer<String, Validator.ErrorSink> callback = (value, errors) -> errors.add();
        Validator<String> validator = Validator.builder(String.class).custom(callback).custom(callback).build();

        assertErrorsAt(validator.validate(null), "# [rule.unsatisfied]", "# [rule.unsatisfied]");
    }

    @Test
    void givenReportingCallbacksAndIndependentFailingRulesWhenValidatingThenCollectsAllFailuresWithoutFailFast() {
        AtomicInteger callbacks = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .notNull()
                .custom((value, errors) -> {
                    callbacks.incrementAndGet();
                    errors.add();
                    errors.add();
                })
                .rule("text.invalid", value -> false)
                .custom((value, errors) -> {
                    callbacks.incrementAndGet();
                    errors.add();
                })
                .build();

        assertErrorsAt(
                validator.validate(null),
                "# [notNull]",
                "# [text.invalid]",
                "# [rule.unsatisfied]",
                "# [rule.unsatisfied]",
                "# [rule.unsatisfied]"
        );
        assertEquals(2, callbacks.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenCustomAddsBeforeThrowingWhenValidatingAtRootOrFieldThenPreservesReportedErrorsAndAddsOneExecutionFailure(
            boolean fieldScope
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add();
                    errors.add();
                    throw new IllegalStateException("custom failed after reporting");
                })
                .build();
        String path = fieldScope ? "#.name" : "#";

        List<ValidationError> errors = validateAtRootOrNameField(validator, fieldScope, null);

        assertErrorsAt(
                errors,
                path + " [rule.unsatisfied]",
                path + " [rule.unsatisfied]",
                path + " [validation.executionFailed]"
        );
        errors.stream()
                .filter(error -> "rule.unsatisfied".equals(error.getCode()))
                .forEach(error -> assertDefaultCustomError(error, path));
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(executionError, IllegalStateException.class, "custom failed after reporting");
    }

    @Test
    void givenCustomAddsBeforeAnExceptionWithABrokenMessageAccessorWhenValidatingThenKeepsBothReportedAndExecutionErrors() {
        ThrowingMessageException failure = new ThrowingMessageException();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add();
                    throw failure;
                })
                .build();

        List<ValidationError> errors = assertDoesNotThrow(() -> validator.validate(null));

        assertErrorsAt(errors, "# [rule.unsatisfied]", "# [validation.executionFailed]");
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(executionError, failure.getClass(), null);
    }

    @Test
    void givenAThrowingSiblingCustomWhenAnotherCallbackAddsThenKeepsTheReportedErrorAndIndependentRuleFailure() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    throw new IllegalStateException("sibling failed");
                })
                .custom((value, errors) -> errors.add())
                .rule("text.invalid", value -> false)
                .build();

        assertErrorsAt(
                validator.validate(null),
                "# [validation.executionFailed]",
                "# [rule.unsatisfied]",
                "# [text.invalid]"
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenConditionalCustomWhenGuardIsFalseOrTrueThenSuppressesOrReportsItsAddedErrorAtTheCurrentPath(
            boolean guard
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "name",
                        Person::getName,
                        name -> name.onlyIf(
                                value -> guard,
                                rules -> rules
                                        .custom((value, errors) -> {
                                            calls.incrementAndGet();
                                            errors.add();
                                        })
                        )
                )
                .build();

        List<ValidationError> errors = validator.validate(new Person());

        assertEquals(guard ? 1 : 0, calls.get());
        if (guard) {
            assertDefaultCustomError(assertSingleErrorAt(errors, "#.name", "rule.unsatisfied"), "#.name");
        } else {
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void givenThrowingExtractorWhenChildCustomWouldAddThenReportsOnlyTheExtractorFailureForThatField() {
        AtomicInteger blockedCalls = new AtomicInteger();
        Function<Person, Address> extractor = person -> {
            throw new IllegalStateException("extractor failed");
        };
        Validator<Person> validator = Validator.builder(Person.class)
                .field("address", extractor, address -> address.custom((value, errors) -> {
                    blockedCalls.incrementAndGet();
                    errors.add();
                }))
                .custom((value, errors) -> errors.add())
                .build();

        assertErrorsAt(
                validator.validate(new Person()),
                "#.address [validation.executionFailed]",
                "# [rule.unsatisfied]"
        );
        assertEquals(0, blockedCalls.get());
    }

    @Test
    void givenReusableReportingValidatorWhenIncludedAtRootAndNestedPathsThenRebasesEachReportedErrorExactlyOnce() {
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> errors.add())
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .field("alias", Person::getName, alias -> alias.onlyIf(value -> true, rules -> rules.include(shared)))
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field("streetName", Address::getStreetName, street -> street.include(shared))
                )
                .build();

        List<ValidationError> original = shared.validate(null);
        List<ValidationError> nested = parent.validate(new Person(new Address("Main Street")));

        assertDefaultCustomError(assertSingleErrorAt(original, "#", "rule.unsatisfied"), "#");
        assertErrorsAt(
                nested,
                "#.name [rule.unsatisfied]",
                "#.alias [rule.unsatisfied]",
                "#.address.streetName [rule.unsatisfied]"
        );
        nested.forEach(error -> assertDefaultCustomError(error, error.getPath()));
        assertDefaultCustomError(assertSingleErrorAt(shared.validate("Ada"), "#", "rule.unsatisfied"), "#");
        assertDefaultCustomError(original.get(0), "#");
    }

    @Test
    void givenTheSameReportingValidatorIncludedTwiceWhenValidatingThenDoesNotDeduplicateItsAddedErrors() {
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> errors.add())
                .build();
        Validator<String> validator = Validator.builder(String.class).include(shared).include(shared).build();

        assertErrorsAt(validator.validate(null), "# [rule.unsatisfied]", "# [rule.unsatisfied]");
    }

    @Test
    void givenAReportingSupertypeValidatorWhenIncludedAtRootAndFieldThenPreservesNodePathsAndTypedValues() {
        Validator<Object> shared = Validator.builder(Object.class)
                .custom((value, errors) -> errors.add())
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .include(shared)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertErrorsAt(validator.validate(new Person()), "# [rule.unsatisfied]", "#.name [rule.unsatisfied]");
    }

    @Test
    void givenReportingCallbacksAddedBetweenBuildsWhenValidatingThenEachTemplateRetainsItsOwnSnapshot() {
        Validator.Builder<String> builder = Validator.builder(String.class)
                .custom((value, errors) -> errors.add());
        Validator<String> first = builder.build();
        builder.custom((value, errors) -> errors.add());
        Validator<String> second = builder.build();

        List<ValidationError> original = first.validate(null);

        assertErrorsAt(original, "# [rule.unsatisfied]");
        assertErrorsAt(second.validate(null), "# [rule.unsatisfied]", "# [rule.unsatisfied]");
        assertErrorsAt(first.validate("Ada"), "# [rule.unsatisfied]");
        assertErrorsAt(original, "# [rule.unsatisfied]");
    }

    @Test
    void givenRepeatedCallsWithDifferentReportCountsWhenValidatingThenKeepsEarlierResultsAndThePassingResultImmutable() {
        Validator<Integer> validator = Validator.builder(Integer.class)
                .custom((count, errors) -> {
                    for (int i = 0; i < count; i++) {
                        errors.add();
                    }
                })
                .build();

        List<ValidationError> first = validator.validate(2);
        List<ValidationError> second = validator.validate(0);
        List<ValidationError> third = validator.validate(1);

        assertErrorsAt(first, "# [rule.unsatisfied]", "# [rule.unsatisfied]");
        assertTrue(second.isEmpty());
        assertErrorsAt(third, "# [rule.unsatisfied]");
        ValidationError extra = new ValidationError("#", "unexpected", "Unexpected error");
        assertAll(
                () -> assertThrows(UnsupportedOperationException.class, () -> first.add(extra)),
                () -> assertThrows(UnsupportedOperationException.class, () -> first.set(0, extra)),
                () -> assertThrows(UnsupportedOperationException.class, () -> first.remove(0)),
                () -> assertThrows(UnsupportedOperationException.class, first::clear),
                () -> assertThrows(UnsupportedOperationException.class, () -> second.add(extra)),
                () -> assertThrows(UnsupportedOperationException.class, third::clear)
        );
        first.forEach(error -> assertDefaultCustomError(error, "#"));
        third.forEach(error -> assertDefaultCustomError(error, "#"));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenRetainedSinkAfterNormalCallbackCompletionWhenAddingThenThrowsIllegalStateExceptionWithoutChangingResults(
            boolean report
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    if (report) {
                        errors.add();
                    }
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, retained.get()::add);
        assertThrows(IllegalStateException.class, retained.get()::add);
        if (report) {
            assertDefaultCustomError(assertSingleErrorAt(errors, "#", "rule.unsatisfied"), "#");
        } else {
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void givenRetainedSinkAfterCallbackThrowsRuntimeExceptionWhenAddingThenRejectsUseAndPreservesBothOriginalErrors() {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    errors.add();
                    throw new IllegalStateException("callback failed");
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, retained.get()::add);
        assertErrorsAt(errors, "# [rule.unsatisfied]", "# [validation.executionFailed]");
    }

    @Test
    void givenCallbackExceptionInspectingItsSinkWhenTheMessageIsReadThenTheCallbackSinkHasAlreadyExpired() {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        AtomicReference<RuntimeException> expiredFailure = new AtomicReference<>();
        RuntimeException failure = new RuntimeException() {
            private static final long serialVersionUID = 1L;

            @Override
            public String getMessage() {
                try {
                    retained.get().add();
                } catch (RuntimeException expired) {
                    expiredFailure.set(expired);
                }
                return "callback failed";
            }
        };
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    errors.add();
                    throw failure;
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertTrue(expiredFailure.get() instanceof IllegalStateException);
        assertErrorsAt(errors, "# [rule.unsatisfied]", "# [validation.executionFailed]");
        ValidationError executionError = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(executionError, failure.getClass(), "callback failed");
    }

    @Test
    void givenRetainedSinkAfterCallbackThrowsJvmErrorWhenAddingThenRejectsUseAndPropagatesTheOriginalJvmError() {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        AssertionError failure = new AssertionError("callback JVM error");
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    errors.add();
                    throw failure;
                })
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(null)));
        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, retained.get()::add);
    }

    @Test
    void givenAnExpiredSinkUsedByAnotherValidationCallbackWhenAddingThenReportsExecutionFailureAtTheNewCallbackPath() {
        AtomicReference<Validator.ErrorSink> expired = new AtomicReference<>();
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add();
                    if ("first".equals(value)) {
                        expired.set(errors);
                    } else {
                        expired.get().add();
                    }
                })
                .build();

        List<ValidationError> original = shared.validate("first");
        List<ValidationError> later = validateAtRootOrNameField(shared, true, "second");

        assertErrorsAt(original, "# [rule.unsatisfied]");
        assertErrorsAt(later, "#.name [rule.unsatisfied]", "#.name [validation.executionFailed]");
        ValidationError executionError = later.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(executionError, IllegalStateException.class, null);
        assertErrorsAt(original, "# [rule.unsatisfied]");
    }

    @Test
    void givenReentrantValidationInsideCustomWhenTheInnerCallbackFinishesThenKeepsTheOuterSinkActiveAndResultsIsolated() {
        AtomicReference<Validator<String>> shared = new AtomicReference<>();
        AtomicReference<List<ValidationError>> innerResults = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> innerSink = new AtomicReference<>();
        AtomicReference<RuntimeException> expiredFailure = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add();
                    if ("outer".equals(value)) {
                        innerResults.set(shared.get().validate("inner"));
                        try {
                            innerSink.get().add();
                        } catch (RuntimeException failure) {
                            expiredFailure.set(failure);
                        }
                        errors.add();
                    } else {
                        innerSink.set(errors);
                    }
                })
                .build();
        shared.set(validator);

        List<ValidationError> outer = validateAtRootOrNameField(validator, true, "outer");

        assertErrorsAt(outer, "#.name [rule.unsatisfied]", "#.name [rule.unsatisfied]");
        assertNotNull(innerResults.get());
        assertErrorsAt(innerResults.get(), "# [rule.unsatisfied]");
        assertTrue(expiredFailure.get() instanceof IllegalStateException);
        assertThrows(IllegalStateException.class, innerSink.get()::add);
        assertErrorsAt(outer, "#.name [rule.unsatisfied]", "#.name [rule.unsatisfied]");
    }

    @Test
    void givenSharedReportingValidatorWhenValidatingConcurrentlyThenKeepsEachCallsCountsPathsAndImmutableResultsIsolated()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                new Person(null, null, 18, Collections.emptyList()),
                new Person("", null, 18, Collections.emptyList()),
                new Person("Ada", null, 18, Collections.emptyList()),
                new Person("Augusta", null, 18, Collections.emptyList())
        );
        String[][] expectedErrors = {
                { "#.name [rule.unsatisfied]" },
                { "#.name [rule.unsatisfied]", "#.name [rule.unsatisfied]" },
                {},
                { "#.name [rule.unsatisfied]", "#.name [rule.unsatisfied]", "#.name [rule.unsatisfied]" }
        };
        CyclicBarrier barrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    awaitConcurrentValidation(barrier);
                    int count = value == null ? 1 : value.isEmpty() ? 2 : value.length() > 3 ? 3 : 0;
                    for (int i = 0; i < count; i++) {
                        errors.add();
                    }
                    awaitConcurrentValidation(barrier);
                })
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertConcurrentResults(validator, inputs, expectedErrors);
    }

    // P017-P019: the user will implement the remaining add overloads together.
    // P016 covers add(); derived targets remain in P020-P021.

    @Test
    void whenInspectingErrorSinkThenExposesAllThreeMetadataAddOverloadsPublicly() {
        assertAll(
                () -> assertNotNull(Validator.ErrorSink.class.getMethod("add", String.class)),
                () -> assertNotNull(Validator.ErrorSink.class.getMethod("add", String.class, String.class)),
                () -> assertNotNull(Validator.ErrorSink.class.getMethod("add", String.class, String.class, Map.class))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenMetadataAddOverloadWhenReportingAtANullRootThenPreservesItsCodeMessageAndAttributes(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> report.accept(errors))
                .build();

        assertAddedMetadata(assertSingleErrorAt(validator.validate(null), "#", code), "#", code, message, attributes);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenMetadataAddOverloadWhenReportingAtANullNestedValueThenUsesTheCompleteCurrentPath(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address
                                .field(
                                        "streetName",
                                        Address::getStreetName,
                                        street -> street
                                                .custom((value, errors) -> report.accept(errors))
                                )
                )
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validator.validate(new Person(new Address(null))), "#.address.streetName", code),
                "#.address.streetName",
                code,
                message,
                attributes
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenMetadataAddOverloadInsideBlockedFieldWhenParentIsNullThenReportsOnlyOneSkippedTraversalError(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.custom((value, errors) -> {
                    calls.incrementAndGet();
                    report.accept(errors);
                }))
                .build();

        assertSingleErrorAt(validator.validate(null), "#.name", "validation.skipped");
        assertEquals(0, calls.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenConditionalMetadataReporterWhenGuardChangesThenSkipsOrReportsAtTheSameFieldNode(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "name",
                        Person::getName,
                        name -> name.onlyIf(
                                value -> value != null,
                                rules -> rules
                                        .custom((value, errors) -> {
                                            calls.incrementAndGet();
                                            report.accept(errors);
                                        })
                        )
                )
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
        assertEquals(0, calls.get());
        assertAddedMetadata(
                assertSingleErrorAt(validator.validate(new Person(new Address("Main Street"))), "#.name", code),
                "#.name",
                code,
                message,
                attributes
        );
        assertEquals(1, calls.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenSharedMetadataReporterWhenIncludedAtDifferentPathsThenRebasesPathsAndPreservesAllMetadata(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> report.accept(errors))
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .field("alias", Person::getName, alias -> alias.include(shared))
                .build();

        List<ValidationError> original = shared.validate(null);
        List<ValidationError> nested = parent.validate(new Person(new Address("Main Street")));

        assertErrorsAt(nested, "#.name [" + code + "]", "#.alias [" + code + "]");
        nested.forEach(error -> assertAddedMetadata(error, error.getPath(), code, message, attributes));
        assertAddedMetadata(assertSingleErrorAt(original, "#", code), "#", code, message, attributes);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenMetadataAddOverloadCalledTwiceWhenValidatingThenRetainsBothErrorsWithoutDeduplication(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    report.accept(errors);
                    report.accept(errors);
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [" + code + "]", "# [" + code + "]");
        errors.forEach(error -> assertAddedMetadata(error, "#", code, message, attributes));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenCallbackReportsMetadataBeforeThrowingWhenValidatingThenKeepsTheReportAndIndependentFailuresAndClosesItsSink(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    report.accept(errors);
                    throw new IllegalStateException("failed after metadata report");
                })
                .rule("independent.invalid", value -> false)
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertErrorsAt(
                errors,
                "#.name [" + code + "]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
        ValidationError reported = errors.stream().filter(error -> code.equals(error.getCode())).findFirst().get();
        assertAddedMetadata(reported, "#.name", code, message, attributes);
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, IllegalStateException.class, "failed after metadata report");
        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, () -> report.accept(retained.get()));
        assertAddedMetadata(reported, "#.name", code, message, attributes);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("metadataAddOverloads")
    void givenMetadataAddOverloadAfterCallbackCompletionWhenReportingThenRejectsExpiredSinkAndPreservesEarlierResults(
            String overload,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    report.accept(errors);
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, () -> report.accept(retained.get()));
        assertAddedMetadata(assertSingleErrorAt(errors, "#", code), "#", code, message, attributes);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidAddMetadata")
    void givenInvalidExplicitAddMetadataWhenCallbackCatchesTheFailureThenAddsNoMalformedErrorAndAllowsFurtherReporting(
            String scenario,
            Consumer<Validator.ErrorSink> invalidReport
    ) {
        AtomicReference<RuntimeException> observed = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    try {
                        invalidReport.accept(errors);
                    } catch (RuntimeException failure) {
                        observed.set(failure);
                    }
                    errors.add();
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(observed.get());
        assertDefaultCustomError(assertSingleErrorAt(errors, "#", "rule.unsatisfied"), "#");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("nullAddMetadata")
    void givenUncaughtInvalidAddMetadataWhenValidatingThenPreservesEarlierReportsRecordsExecutionFailureAndContinuesRules(
            String scenario,
            Consumer<Validator.ErrorSink> invalidReport
    ) {
        AtomicInteger reachedAfterInvalidCall = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add();
                    invalidReport.accept(errors);
                    reachedAfterInvalidCall.incrementAndGet();
                })
                .rule("independent.invalid", value -> false)
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertErrorsAt(
                errors,
                "#.name [rule.unsatisfied]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
        assertEquals(0, reachedAfterInvalidCall.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("expiredAddOverloadsWithInvalidMetadata")
    void givenExpiredSinkAndInvalidMetadataWhenCallingAnAddOverloadThenRejectsUseWithIllegalStateException(
            String overload,
            Consumer<Validator.ErrorSink> invalidReport
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> retained.set(errors))
                .build();

        assertTrue(validator.validate(null).isEmpty());

        assertNotNull(retained.get());
        assertThrows(IllegalStateException.class, () -> invalidReport.accept(retained.get()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("addOverloadsWithNonblankCodes")
    void givenNonblankCodeContainingWhitespaceOrPathSyntaxWhenReportingThenPreservesTheCodeWithoutChangingTheNodePath(
            String scenario,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> report.accept(errors))
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validateAtRootOrNameField(validator, true, null), "#.name", code),
                "#.name",
                code,
                message,
                attributes
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("addOverloadsWithBlankMessages")
    void givenExplicitBlankMessageWhenReportingWithOrWithoutAttributesThenPreservesTheExactMessage(
            String scenario,
            Consumer<Validator.ErrorSink> report,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> report.accept(errors))
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validator.validate(null), "#", "message.override"),
                "#",
                "message.override",
                message,
                attributes
        );
    }

    @Test
    void givenAllFourAddOverloadsInOneCallbackWhenReportingThenKeepsEachErrorsDefaultsAndOverridesIndependent() {
        Map<String, Object> attributes = Collections.singletonMap("min", 18);
        String defaultMessage = defaultCustomMessage();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("rich", "Rich message", attributes);
                    errors.add("message", "Explicit message");
                    errors.add("code");
                    errors.add();
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [rich]", "# [message]", "# [code]", "# [rule.unsatisfied]");
        assertAddedMetadata(
                errors.stream().filter(error -> "rich".equals(error.getCode())).findFirst().get(),
                "#",
                "rich",
                "Rich message",
                attributes
        );
        assertAddedMetadata(
                errors.stream().filter(error -> "message".equals(error.getCode())).findFirst().get(),
                "#",
                "message",
                "Explicit message",
                Collections.emptyMap()
        );
        assertAddedMetadata(
                errors.stream().filter(error -> "code".equals(error.getCode())).findFirst().get(),
                "#",
                "code",
                defaultMessage,
                Collections.emptyMap()
        );
        assertDefaultCustomError(
                errors.stream().filter(error -> "rule.unsatisfied".equals(error.getCode())).findFirst().get(),
                "#"
        );
    }

    @Test
    void givenExplicitEmptyAttributesWhenReportingThenStillAddsAnErrorWithTheSuppliedCodeAndMessage() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.add("custom.code", "Custom message", Collections.emptyMap()))
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validator.validate(null), "#", "custom.code"),
                "#",
                "custom.code",
                "Custom message",
                Collections.emptyMap()
        );
    }

    @Test
    void givenTypedIntegerAndWildcardNumberAttributeMapsWhenReportingThenAcceptsThemWithoutCastsAndPreservesValueTypes() {
        Map<String, Integer> integerAttributes = Collections.singletonMap("min", 18);
        Map<String, ? extends Number> numberAttributes = Collections.singletonMap("max", 120L);
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("minimum", "Minimum required", integerAttributes);
                    errors.add("maximum", "Maximum exceeded", numberAttributes);
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [minimum]", "# [maximum]");
        ValidationError minimum = errors.stream().filter(error -> "minimum".equals(error.getCode())).findFirst().get();
        ValidationError maximum = errors.stream().filter(error -> "maximum".equals(error.getCode())).findFirst().get();
        assertEquals(integerAttributes, minimum.getAttributes());
        assertEquals(numberAttributes, maximum.getAttributes());
        assertTrue(minimum.getAttributes().get("min") instanceof Integer);
        assertTrue(maximum.getAttributes().get("max") instanceof Long);
    }

    @Test
    void givenHeterogeneousAttributesIncludingMetadataNamesWhenReportingThenKeepsThemAsAttributesWithoutOverridingErrorMetadata() {
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("path", "#.elsewhere");
        attributes.put("code", "another.code");
        attributes.put("message", "Another message");
        attributes.put("min", 18);
        attributes.put("inclusive", true);
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.add("actual.code", "Actual message", attributes))
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validateAtRootOrNameField(validator, true, null), "#.name", "actual.code"),
                "#.name",
                "actual.code",
                "Actual message",
                attributes
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenMutableAttributeMapWhenItChangesAfterAddBeforeCallbackReturnsThenRetainsTheSnapshotAtTheAddCall(
            boolean initiallyEmpty
    ) {
        Map<String, Object> source = new HashMap<>();
        if (!initiallyEmpty) {
            source.put("min", 18);
        }
        Map<String, Object> expected = new HashMap<>(source);
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("custom.code", "Custom message", source);
                    source.put("min", 21);
                    source.put("max", 120);
                })
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "custom.code");

        assertAddedMetadata(error, "#", "custom.code", "Custom message", expected);
        source.clear();
        assertAddedMetadata(error, "#", "custom.code", "Custom message", expected);
    }

    @Test
    void givenUnmodifiableAttributesViewWhenItsBackingMapChangesAfterAddThenPreservesTheOriginalAttributeValues() {
        Map<String, Object> source = new HashMap<>();
        source.put("min", 18);
        Map<String, Object> view = Collections.unmodifiableMap(source);
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("custom.code", "Custom message", view);
                    source.put("min", 21);
                })
                .build();

        assertAddedMetadata(
                assertSingleErrorAt(validator.validate(null), "#", "custom.code"),
                "#",
                "custom.code",
                "Custom message",
                Collections.singletonMap("min", 18)
        );
    }

    @Test
    void givenTheSameMutableAttributesUsedForTwoReportsWhenChangedBetweenAddsThenEachErrorKeepsItsOwnSnapshot() {
        Map<String, Object> source = new HashMap<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    source.put("min", 18);
                    errors.add("first", "First message", source);
                    source.put("min", 21);
                    errors.add("second", "Second message", source);
                    source.clear();
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [first]", "# [second]");
        assertAddedMetadata(
                errors.stream().filter(error -> "first".equals(error.getCode())).findFirst().get(),
                "#",
                "first",
                "First message",
                Collections.singletonMap("min", 18)
        );
        assertAddedMetadata(
                errors.stream().filter(error -> "second".equals(error.getCode())).findFirst().get(),
                "#",
                "second",
                "Second message",
                Collections.singletonMap("min", 21)
        );
    }

    @Test
    void givenRichReportedAttributesWhenMutatingTheReturnedMapOrItsViewsThenRejectsChangesAndPreservesTheReport() {
        Validator<String> validator = Validator.builder(String.class)
                .custom(
                        (value, errors) -> errors
                                .add("custom.code", "Custom message", Collections.singletonMap("min", 18))
                )
                .build();
        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "custom.code");
        Map<String, Object> attributes = error.getAttributes();
        Map.Entry<String, Object> entry = attributes.entrySet().iterator().next();
        Iterator<Map.Entry<String, Object>> entries = attributes.entrySet().iterator();
        entries.next();

        assertImmutableAttributes(error);
        assertAll(
                () -> assertThrows(UnsupportedOperationException.class, attributes::clear),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.remove("min")),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.replace("min", 21)),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.compute("min", (key, value) -> 21)
                ),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.merge("min", 21, (oldValue, newValue) -> newValue)
                ),
                () -> assertThrows(UnsupportedOperationException.class, () -> entry.setValue(21)),
                () -> assertThrows(UnsupportedOperationException.class, entries::remove),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.keySet().remove("min")),
                () -> assertThrows(UnsupportedOperationException.class, () -> attributes.values().remove(18))
        );
        assertAddedMetadata(error, "#", "custom.code", "Custom message", Collections.singletonMap("min", 18));
    }

    @Test
    void givenRichReportsAcrossValidationCallsWhenTheInputAndSourceMapChangeThenEarlierResultsKeepTheirOriginalAttributes() {
        Map<String, Object> source = new HashMap<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    source.put("length", value.length());
                    errors.add("text.invalid", "Text is invalid", source);
                })
                .build();

        List<ValidationError> first = validator.validate("Ada");
        List<ValidationError> second = validator.validate("Augusta");
        source.clear();

        assertAddedMetadata(
                assertSingleErrorAt(first, "#", "text.invalid"),
                "#",
                "text.invalid",
                "Text is invalid",
                Collections.singletonMap("length", 3)
        );
        assertAddedMetadata(
                assertSingleErrorAt(second, "#", "text.invalid"),
                "#",
                "text.invalid",
                "Text is invalid",
                Collections.singletonMap("length", 7)
        );
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, second::clear);
    }

    @Test
    void givenUnreadableAttributeMapWhenAddingThenRecordsExecutionFailureWithoutAddingAPartialRichError() {
        IllegalStateException failure = new IllegalStateException("attributes unavailable");
        Map<String, Object> attributes = new java.util.AbstractMap<String, Object>() {
            @Override
            public Set<Entry<String, Object>> entrySet() {
                throw failure;
            }
        };
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("before.invalid");
                    errors.add("rich.invalid", "Rich error", attributes);
                })
                .rule("independent.invalid", value -> false)
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [before.invalid]", "# [validation.executionFailed]", "# [independent.invalid]");
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, failure.getClass(), "attributes unavailable");
    }

    @Test
    void givenRichReportBeforeCallbackThrowsJvmErrorWhenValidatingThenPropagatesTheSameErrorAndExpiresTheSink() {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        AssertionError failure = new AssertionError("callback JVM error");
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    retained.set(errors);
                    errors.add("custom.code", "Custom message", Collections.singletonMap("min", 18));
                    throw failure;
                })
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(null)));
        assertNotNull(retained.get());
        assertThrows(
                IllegalStateException.class,
                () -> retained.get().add("custom.code", "Custom message", Collections.singletonMap("min", 18))
        );
    }

    @Test
    void givenReentrantRichReportingWhenAnInnerValidationRunsThenKeepsOuterAndInnerPathsAttributesAndSinksIndependent() {
        AtomicReference<Validator<String>> shared = new AtomicReference<>();
        AtomicReference<List<ValidationError>> innerResults = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("text.invalid", "Text is invalid", Collections.singletonMap("length", value.length()));
                    if ("outer".equals(value)) {
                        innerResults.set(shared.get().validate("in"));
                        errors.add("outer.after", "Outer report", Collections.singletonMap("length", value.length()));
                    }
                })
                .build();
        shared.set(validator);

        List<ValidationError> outer = validateAtRootOrNameField(validator, true, "outer");

        assertErrorsAt(outer, "#.name [text.invalid]", "#.name [outer.after]");
        assertNotNull(innerResults.get());
        assertAddedMetadata(
                assertSingleErrorAt(innerResults.get(), "#", "text.invalid"),
                "#",
                "text.invalid",
                "Text is invalid",
                Collections.singletonMap("length", 2)
        );
        for (ValidationError error : outer) {
            assertEquals(Collections.singletonMap("length", 5), error.getAttributes());
            assertEquals("#.name", error.getPath());
        }
    }

    @Test
    void givenRichReportingValidatorSharedAcrossThreadsWhenValidatingThenKeepsAttributeSnapshotsAndPathsIsolated()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                new Person("Ada", null, 18, Collections.emptyList()),
                new Person("Augusta", null, 18, Collections.emptyList()),
                new Person("", null, 18, Collections.emptyList()),
                new Person("Grace", null, 18, Collections.emptyList())
        );
        String[][] expectedErrors = {
                { "#.name [text.invalid]" }, { "#.name [text.invalid]" },
                { "#.name [text.invalid]" }, { "#.name [text.invalid]" }
        };
        CyclicBarrier barrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Map<String, Object> attributes = new HashMap<>();
                    attributes.put("length", value.length());
                    awaitConcurrentValidation(barrier);
                    errors.add("text.invalid", "Text is invalid", attributes);
                    attributes.put("length", -1);
                    awaitConcurrentValidation(barrier);
                })
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertConcurrentResults(
                validator,
                inputs,
                expectedErrors,
                (person, errors) -> assertAddedMetadata(
                        errors.get(0),
                        "#.name",
                        "text.invalid",
                        "Text is invalid",
                        Collections.singletonMap("length", person.getName().length())
                )
        );
    }

    // P020: ErrorSink.field(name). Select an error target without extracting a
    // value or changing the original sink's path.

    @Test
    void whenInspectingSinkFieldMethodThenExposesAPublicStringSelectorReturningErrorSink()
            throws NoSuchMethodException {
        assertEquals(
                Validator.ErrorSink.class,
                Validator.ErrorSink.class.getMethod("field", String.class).getReturnType()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "child", " child ", "\u2003child\u3000", "postal address", "\u00A0", "街道" })
    void givenValidSinkFieldNameWhenReportingThenAppendsItsExactTextToTheCurrentPath(String name) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.field(name).add())
                .build();

        assertDefaultCustomError(
                assertSingleErrorAt(validator.validate(null), "#." + name, "rule.unsatisfied"),
                "#." + name
        );
    }

    @Test
    void givenSinkFieldSelectionWithoutAddWhenCallbackCompletesThenReturnsADerivedTargetWithoutReportingAnError() {
        AtomicReference<Validator.ErrorSink> root = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> derived = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    root.set(errors);
                    derived.set(errors.field("missingProperty"));
                })
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertNotNull(root.get());
        assertNotNull(derived.get());
        assertNotSame(root.get(), derived.get());
    }

    @Test
    void givenParentAndSiblingFieldTargetsWhenReportingAfterMoreSelectionsThenEachTargetRetainsItsOwnPath() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink first = errors.field("first");
                    Validator.ErrorSink second = errors.field("second");
                    first.add("first.before");
                    errors.add("root");
                    second.add("second");
                    first.field("unused");
                    first.add("first.after");
                })
                .build();

        assertErrorsAt(
                validator.validate(null),
                "#.first [first.before]",
                "# [root]",
                "#.second [second]",
                "#.first [first.after]"
        );
    }

    @Test
    void givenRepeatedSinkFieldNamesWhenReportingThenPreservesEveryDeclaredSegmentWithoutDeduplicatingThem() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.field("address").field("address").add("address.invalid"))
                .build();

        assertSingleErrorAt(validator.validate(null), "#.address.address", "address.invalid");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n",
            ".", "[", "]", "#", "address.street", "items[0]", "#.name", "a#b"
    })
    void givenInvalidSinkFieldNameWhenCallbackCatchesSelectionFailureThenRejectsImmediatelyAndKeepsTheParentUsable(
            String name
    ) {
        AtomicReference<RuntimeException> observed = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("before");
                    try {
                        errors.field(name);
                    } catch (RuntimeException failure) {
                        observed.set(failure);
                    }
                    errors.add("after");
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(observed.get());
        assertErrorsAt(errors, "# [before]", "# [after]");
    }

    @Test
    void givenUncaughtInvalidFieldSelectionOnADerivedSinkWhenValidatingThenReportsExecutionFailureAtTheCallbackNode() {
        AtomicInteger reachedAfterInvalidSelection = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = errors.field("valid");
                    target.add("before");
                    target.field("invalid.segment");
                    reachedAfterInvalidSelection.incrementAndGet();
                })
                .rule("independent.invalid", value -> false)
                .build();

        assertErrorsAt(
                validateAtRootOrNameField(validator, true, null),
                "#.name.valid [before]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
        assertEquals(0, reachedAfterInvalidSelection.get());
    }

    // P021: ErrorSink.atIndex(index). Select a zero-based path segment without
    // inspecting the current value or checking collection bounds.

    @Test
    void whenInspectingSinkAtIndexMethodThenExposesAPublicIntSelectorReturningErrorSink() throws NoSuchMethodException {
        assertEquals(
                Validator.ErrorSink.class,
                Validator.ErrorSink.class.getMethod("atIndex", int.class).getReturnType()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 12, Integer.MAX_VALUE })
    void givenNonnegativeSinkIndexWhenReportingOnANullRootThenAppendsTheExactZeroBasedDecimalIndex(int index) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.atIndex(index).add())
                .build();

        String path = "#[" + index + "]";
        assertDefaultCustomError(assertSingleErrorAt(validator.validate(null), path, "rule.unsatisfied"), path);
    }

    @Test
    void givenSinkIndexSelectionWithoutAddWhenCallbackCompletesThenReturnsADerivedTargetWithoutReportingAnError() {
        AtomicReference<Validator.ErrorSink> root = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> derived = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    root.set(errors);
                    derived.set(errors.atIndex(Integer.MAX_VALUE));
                })
                .build();

        assertTrue(validator.validate("not a collection").isEmpty());
        assertNotNull(root.get());
        assertNotNull(derived.get());
        assertNotSame(root.get(), derived.get());
    }

    @Test
    void givenParentAndSiblingIndexTargetsWhenReportingAfterMoreSelectionsThenEachTargetRetainsItsOwnPath() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink first = errors.atIndex(0);
                    Validator.ErrorSink second = errors.atIndex(3);
                    first.add("first.before");
                    errors.add("root");
                    second.add("second");
                    first.atIndex(2);
                    first.add("first.after");
                })
                .build();

        assertErrorsAt(
                validator.validate(null),
                "#[0] [first.before]",
                "# [root]",
                "#[3] [second]",
                "#[0] [first.after]"
        );
    }

    @Test
    void givenRepeatedSinkIndexesWhenReportingThenPreservesEveryIndexSegmentWithoutIncrementingOrDeduplicatingThem() {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> errors.atIndex(0).atIndex(0).add("entry.invalid"))
                .build();

        assertSingleErrorAt(validator.validate(null), "#[0][0]", "entry.invalid");
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, -10, Integer.MIN_VALUE })
    void givenNegativeSinkIndexWhenCallbackCatchesSelectionFailureThenRejectsImmediatelyAndKeepsTheParentUsable(
            int index
    ) {
        AtomicReference<RuntimeException> observed = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    errors.add("before");
                    try {
                        errors.atIndex(index);
                    } catch (RuntimeException failure) {
                        observed.set(failure);
                    }
                    errors.add("after");
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertNotNull(observed.get());
        assertErrorsAt(errors, "# [before]", "# [after]");
    }

    @Test
    void givenUncaughtNegativeIndexSelectionOnADerivedSinkWhenValidatingThenReportsExecutionFailureAtTheCallbackNode() {
        AtomicInteger reachedAfterInvalidSelection = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = errors.atIndex(1);
                    target.add("before");
                    target.atIndex(-1);
                    reachedAfterInvalidSelection.incrementAndGet();
                })
                .rule("independent.invalid", value -> false)
                .build();

        assertErrorsAt(
                validateAtRootOrNameField(validator, true, null),
                "#.name[1] [before]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
        assertEquals(0, reachedAfterInvalidSelection.get());
    }

    @Test
    void givenMapKeysWhoseToStringThrowsWhenReportingAtEncounterIndexesThenBuildsNumericPathsWithoutStringifyingKeys() {
        Object key = new Object() {
            @Override
            public String toString() {
                throw new AssertionError("Map keys must not be stringified");
            }
        };
        Map<Object, String> contacts = new LinkedHashMap<>();
        contacts.put("first", "present");
        contacts.put(key, null);
        Validator<Person> validator = Validator.builder(Person.class)
                .field("contacts", person -> contacts, rules -> rules.custom((values, errors) -> {
                    int index = 0;
                    for (Map.Entry<Object, String> entry : values.entrySet()) {
                        if (entry.getValue() == null) {
                            errors.atIndex(index).field("number").add("number.required");
                        }
                        index++;
                    }
                }))
                .build();

        assertSingleErrorAt(validator.validate(new Person()), "#.contacts[1].number", "number.required");
    }

    // P020-P021 integration: compose paths while sharing one callback-scoped
    // collector and lifecycle across all derived targets.

    @ParameterizedTest(name = "{0}")
    @MethodSource("composedSinkPathCases")
    void givenComposedSinkTargetsWhenReportingAtRootOrExtractedNodeThenAppendsAllSegmentsToThatNodesPath(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix,
            boolean fieldScope
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom(
                        (value, errors) -> select.apply(errors)
                                .add("target.invalid", "Invalid target", Collections.singletonMap("min", 18))
                )
                .build();
        String path = (fieldScope ? "#.name" : "#") + suffix;

        assertAddedMetadata(
                assertSingleErrorAt(validateAtRootOrNameField(validator, fieldScope, null), path, "target.invalid"),
                path,
                "target.invalid",
                "Invalid target",
                Collections.singletonMap("min", 18)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("derivedSinkReportingCases")
    void givenFieldOrIndexTargetWhenUsingAnyAddOverloadThenReportsAtTheDerivedPathWithTheSuppliedMetadata(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix,
            Consumer<Validator.ErrorSink> report,
            String code,
            String message,
            Map<String, Object> attributes
    ) {
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> report.accept(select.apply(errors)))
                .build();
        String path = "#.name" + suffix;

        assertAddedMetadata(
                assertSingleErrorAt(validateAtRootOrNameField(validator, true, null), path, code),
                path,
                code,
                message,
                attributes
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenGuardedDerivedTargetWhenGuardIsFalseOrTrueThenSkipsOrReportsWithoutAddingAConditionalPathSegment(
            boolean guard
    ) {
        AtomicInteger calls = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> guard, rules -> rules.custom((value, errors) -> {
                    calls.incrementAndGet();
                    errors.field("detail").atIndex(1).add("detail.invalid");
                }))
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertEquals(guard ? 1 : 0, calls.get());
        if (guard) {
            assertSingleErrorAt(errors, "#.name.detail[1]", "detail.invalid");
        } else {
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void givenSharedSupertypeValidatorReportingToDerivedTargetsWhenIncludedAtDifferentNodesThenRebasesEachPathExactlyOnce() {
        Validator<Object> shared = Validator.builder(Object.class)
                .custom(
                        (value, errors) -> errors.field("details")
                                .atIndex(2)
                                .field("bad")
                                .add("shared.invalid", "Shared error", Collections.singletonMap("min", 18))
                )
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .include(shared)
                .field("name", Person::getName, name -> name.include(shared))
                .field("alias", Person::getName, alias -> alias.onlyIf(value -> true, rules -> rules.include(shared)))
                .build();

        List<ValidationError> original = shared.validate(null);
        List<ValidationError> nested = parent.validate(new Person(new Address("Main Street")));

        assertSingleErrorAt(original, "#.details[2].bad", "shared.invalid");
        assertErrorsAt(
                nested,
                "#.details[2].bad [shared.invalid]",
                "#.name.details[2].bad [shared.invalid]",
                "#.alias.details[2].bad [shared.invalid]"
        );
        nested.forEach(
                error -> assertAddedMetadata(
                        error,
                        error.getPath(),
                        "shared.invalid",
                        "Shared error",
                        Collections.singletonMap("min", 18)
                )
        );
        assertSingleErrorAt(shared.validate(new Person()), "#.details[2].bad", "shared.invalid");
        assertSingleErrorAt(original, "#.details[2].bad", "shared.invalid");
    }

    @Test
    void givenInvalidSelectionsCaughtAfterCreatingASiblingTargetWhenReportingThenKeepsBothParentAndExistingTargetUsable() {
        AtomicInteger rejectedSelections = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink safe = errors.field("safe");
                    try {
                        errors.field("invalid.segment");
                    } catch (RuntimeException failure) {
                        rejectedSelections.incrementAndGet();
                    }
                    try {
                        errors.atIndex(-1);
                    } catch (RuntimeException failure) {
                        rejectedSelections.incrementAndGet();
                    }
                    safe.add("safe");
                    errors.add("root");
                })
                .build();

        assertErrorsAt(validator.validate(null), "#.safe [safe]", "# [root]");
        assertEquals(2, rejectedSelections.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("derivedSinkTargets")
    void givenRetainedDerivedSinkAfterNormalCallbackCompletionWhenReportingOrSelectingThenRejectsAllOperationsImmediately(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = select.apply(errors);
                    retained.set(target);
                    target.add("reported");
                })
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertSingleErrorAt(errors, "#.name" + suffix, "reported");
        assertNotNull(retained.get());
        assertExpiredSinkOperations(retained.get());
        assertSingleErrorAt(errors, "#.name" + suffix, "reported");
    }

    @Test
    void givenRootSiblingAndIntermediateTargetsWhenTheCallbackEndsThenExpiresEveryViewUsingTheSameLifecycle() {
        List<Validator.ErrorSink> views = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink first = errors.field("first");
                    Validator.ErrorSink second = errors.field("second");
                    Validator.ErrorSink indexed = first.atIndex(1);
                    Validator.ErrorSink leaf = indexed.field("sku");
                    Validator.ErrorSink other = second.atIndex(2);
                    views.addAll(Arrays.asList(errors, first, second, indexed, leaf, other));
                    views.forEach(target -> target.add("reported"));
                })
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertErrorsAt(
                errors,
                "#.name [reported]",
                "#.name.first [reported]",
                "#.name.second [reported]",
                "#.name.first[1] [reported]",
                "#.name.first[1].sku [reported]",
                "#.name.second[2] [reported]"
        );
        assertEquals(6, views.size());
        views.forEach(ValidatorTest::assertExpiredSinkOperations);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("derivedSinkTargets")
    void givenDerivedReportBeforeCallbackThrowsRuntimeExceptionWhenValidatingThenRetainsTheReportAndExpiresTheTarget(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = select.apply(errors);
                    retained.set(target);
                    target.add("reported");
                    throw new IllegalStateException("callback failed");
                })
                .rule("independent.invalid", value -> false)
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertErrorsAt(
                errors,
                "#.name" + suffix + " [reported]",
                "#.name [validation.executionFailed]",
                "#.name [independent.invalid]"
        );
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, IllegalStateException.class, "callback failed");
        assertNotNull(retained.get());
        assertExpiredSinkOperations(retained.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("derivedSinkTargets")
    void givenDerivedReportBeforeCallbackThrowsJvmErrorWhenValidatingThenPropagatesThatErrorAndExpiresTheTarget(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        AssertionError failure = new AssertionError("callback JVM error");
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = select.apply(errors);
                    retained.set(target);
                    target.add("reported");
                    throw failure;
                })
                .build();

        assertSame(
                failure,
                assertThrows(AssertionError.class, () -> validateAtRootOrNameField(validator, true, null))
        );
        assertNotNull(retained.get());
        assertExpiredSinkOperations(retained.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("derivedSinkTargets")
    void givenCallbackExceptionInspectingADerivedSinkWhenItsMessageIsReadThenTheDerivedSinkHasAlreadyExpired(
            String scenario,
            Function<Validator.ErrorSink, Validator.ErrorSink> select,
            String suffix
    ) {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        AtomicReference<RuntimeException> expiredFailure = new AtomicReference<>();
        RuntimeException failure = new RuntimeException() {
            private static final long serialVersionUID = 1L;

            @Override
            public String getMessage() {
                try {
                    retained.get().add("late");
                } catch (RuntimeException expired) {
                    expiredFailure.set(expired);
                }
                return "callback failed";
            }
        };
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = select.apply(errors);
                    retained.set(target);
                    target.add("reported");
                    throw failure;
                })
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertTrue(expiredFailure.get() instanceof IllegalStateException);
        assertErrorsAt(errors, "#.name" + suffix + " [reported]", "#.name [validation.executionFailed]");
        ValidationError execution = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(execution, failure.getClass(), "callback failed");
    }

    @Test
    void givenReentrantValidationWithDerivedTargetsWhenTheInnerCallbackEndsThenKeepsOuterTargetsActiveAndContextsIsolated() {
        AtomicReference<Validator<String>> shared = new AtomicReference<>();
        AtomicReference<List<ValidationError>> innerResults = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> outerTarget = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> innerTarget = new AtomicReference<>();
        AtomicReference<RuntimeException> expiredFailure = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = errors.field("payload").atIndex(0);
                    target.add("initial", "Initial report", Collections.singletonMap("length", value.length()));
                    if ("outer".equals(value)) {
                        outerTarget.set(target);
                        innerResults.set(shared.get().validate("in"));
                        try {
                            innerTarget.get().add("late");
                        } catch (RuntimeException failure) {
                            expiredFailure.set(failure);
                        }
                        target.add("after", "Outer report", Collections.singletonMap("length", value.length()));
                    } else {
                        innerTarget.set(target);
                    }
                })
                .build();
        shared.set(validator);

        List<ValidationError> outer = validateAtRootOrNameField(validator, true, "outer");

        assertErrorsAt(outer, "#.name.payload[0] [initial]", "#.name.payload[0] [after]");
        assertNotNull(innerResults.get());
        assertAddedMetadata(
                assertSingleErrorAt(innerResults.get(), "#.payload[0]", "initial"),
                "#.payload[0]",
                "initial",
                "Initial report",
                Collections.singletonMap("length", 2)
        );
        outer.forEach(error -> assertEquals(Collections.singletonMap("length", 5), error.getAttributes()));
        assertTrue(expiredFailure.get() instanceof IllegalStateException);
        assertNotNull(outerTarget.get());
        assertNotNull(innerTarget.get());
        assertExpiredSinkOperations(outerTarget.get());
        assertExpiredSinkOperations(innerTarget.get());
    }

    @Test
    void givenDifferentDerivedPathsAcrossValidationCallsWhenReusingTheTemplateThenKeepsEarlierPathsAndResultsImmutable() {
        List<Validator.ErrorSink> targets = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink target = errors.field(value == null ? "missing" : "present")
                            .atIndex(value == null ? 0 : 1);
                    targets.add(target);
                    target.add("target.invalid");
                })
                .build();

        List<ValidationError> first = validateAtRootOrNameField(validator, true, null);
        List<ValidationError> second = validateAtRootOrNameField(validator, true, "Ada");
        List<ValidationError> third = validateAtRootOrNameField(validator, true, null);

        assertSingleErrorAt(first, "#.name.missing[0]", "target.invalid");
        assertSingleErrorAt(second, "#.name.present[1]", "target.invalid");
        assertSingleErrorAt(third, "#.name.missing[0]", "target.invalid");
        assertThrows(UnsupportedOperationException.class, first::clear);
        assertThrows(UnsupportedOperationException.class, second::clear);
        assertThrows(UnsupportedOperationException.class, third::clear);
        assertEquals(3, targets.size());
        targets.forEach(ValidatorTest::assertExpiredSinkOperations);
        assertSingleErrorAt(first, "#.name.missing[0]", "target.invalid");
    }

    @Test
    void givenExpiredDerivedTargetWhenAnotherCallbackUsesTheSamePathThenDoesNotReviveTheOldTargetsReportingOrSelection() {
        AtomicReference<Validator.ErrorSink> expired = new AtomicReference<>();
        List<RuntimeException> rejections = new ArrayList<>();
        List<Consumer<Validator.ErrorSink>> staleOperations = Arrays.asList(
                errors -> errors.add("stale"),
                errors -> errors.field("stale"),
                errors -> errors.atIndex(3)
        );
        Validator<String> validator = Validator.builder(String.class)
                .custom((value, errors) -> {
                    Validator.ErrorSink current = errors.field("child").atIndex(0);
                    current.add("current");
                    if ("first".equals(value)) {
                        expired.set(current);
                    } else {
                        for (Consumer<Validator.ErrorSink> operation : staleOperations) {
                            try {
                                operation.accept(expired.get());
                            } catch (RuntimeException failure) {
                                rejections.add(failure);
                            }
                        }
                        current.add("after");
                    }
                })
                .build();

        List<ValidationError> first = validator.validate("first");
        List<ValidationError> second = validator.validate("second");

        assertSingleErrorAt(first, "#.child[0]", "current");
        assertErrorsAt(second, "#.child[0] [current]", "#.child[0] [after]");
        assertEquals(3, rejections.size());
        assertTrue(rejections.stream().allMatch(failure -> failure instanceof IllegalStateException));
        assertNotNull(expired.get());
        assertExpiredSinkOperations(expired.get());
    }

    @Test
    void givenDerivedTargetsSharedThroughOneValidatorWhenValidatingConcurrentlyThenKeepsPathsMetadataAndResultsIsolated()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                new Person("Ada", null, 18, Collections.emptyList()),
                new Person("Augusta", null, 18, Collections.emptyList()),
                new Person("", null, 18, Collections.emptyList()),
                new Person(null, null, 18, Collections.emptyList())
        );
        String[] expected = {
                "#.name.data[2].value [value.invalid]", "#.name[1].other [other.invalid]", "#.name [whole.invalid]"
        };
        String[][] expectedErrors = { expected, expected, expected, expected };
        CyclicBarrier barrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> {
                    awaitConcurrentValidation(barrier);
                    Validator.ErrorSink target = errors.field("data").atIndex(2).field("value");
                    target.add(
                            "value.invalid",
                            "Invalid value",
                            Collections.singletonMap("length", value == null ? -1 : value.length())
                    );
                    errors.atIndex(1).field("other").add("other.invalid");
                    errors.add("whole.invalid");
                    awaitConcurrentValidation(barrier);
                })
                .build();
        Validator<Person> validator = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(shared))
                .build();

        assertConcurrentResults(validator, inputs, expectedErrors, (person, errors) -> {
            ValidationError error = errors.stream()
                    .filter(item -> "value.invalid".equals(item.getCode()))
                    .findFirst()
                    .get();
            assertAddedMetadata(
                    error,
                    "#.name.data[2].value",
                    "value.invalid",
                    "Invalid value",
                    Collections.singletonMap("length", person.getName() == null ? -1 : person.getName().length())
            );
        });
    }

    // P022-P025: anyOf overloads and builder-consumer options. Options are
    // ordered at runtime; errors within an option have no promised order.

    @Test
    void whenInspectingAnyOfMethodsThenExposesInheritedSelfTypedOverloadsAndTheFluentOptionMethod()
            throws NoSuchMethodException {
        assertEquals(
                Validator.NodeBuilder.class,
                Validator.Builder.class.getMethod("anyOf", String.class, String.class, Consumer.class).getReturnType()
        );
        assertEquals(
                Validator.NodeBuilder.class,
                Validator.Builder.class.getMethod("anyOf", String.class, Consumer.class).getReturnType()
        );
        assertEquals(
                Validator.NodeBuilder.class,
                Validator.Builder.class.getMethod("anyOf", Consumer.class).getReturnType()
        );
        assertEquals(
                Validator.AnyOfOptions.class,
                Validator.AnyOfOptions.class.getMethod("option", Consumer.class).getReturnType()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenAnyOfOverloadWhenRegisteringThenReturnsTheSameParentBuilderWithoutEvaluatingPredicates(int overload) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        AtomicInteger evaluations = new AtomicInteger();

        assertSame(builder, registerAnyOf(builder, overload, choices -> choices.option(rules -> rules.rule(value -> {
            evaluations.incrementAndGet();
            return false;
        }))));
        Validator<String> validator = builder.build();
        assertEquals(0, evaluations.get());

        assertEquals(1, validator.validate("value").size());
        assertEquals(1, evaluations.get());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenAllOptionsFailWhenUsingAnyOfOverloadThenReportsItsOwnCodeAndMessageAtTheCurrentNode(int overload) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        registerAnyOf(
                builder,
                overload,
                choices -> choices.option(
                        rules -> rules
                                .rule("branch.invalid", "Branch message", value -> false)
                )
        );

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(builder.build(), true, null),
                "#.name",
                overload == 2 ? "anyOf.unsatisfied" : "choice.invalid"
        );

        assertEquals(
                overload == 0 ? "Choose a valid alternative" : "At least one alternative must be satisfied",
                error.getMessage()
        );
        assertAnyOfOptionIndexes(error, 0);
        assertAddedMetadata(
                anyOfOptionErrors(error, 0).get(0),
                "#.name",
                "branch.invalid",
                "Branch message",
                Collections.emptyMap()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenNullAnyOfCallbackWhenConfiguringThenRejectsNoLaterThanBuild(int overload) {
        assertThrows(
                RuntimeException.class,
                () -> registerAnyOf(Validator.builder(String.class), overload, null).build()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenNoAnyOfOptionsWhenConfiguringThenRejectsNoLaterThanBuild(int overload) {
        assertThrows(
                RuntimeException.class,
                () -> registerAnyOf(Validator.builder(String.class), overload, choices -> {
                }).build()
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidAnyOfCodes")
    void givenNullOrBlankAnyOfCodeWhenConfiguringThenRejectsNoLaterThanBuild(int overload, String code) {
        assertThrows(RuntimeException.class, () -> {
            Validator.Builder<String> builder = Validator.builder(String.class);
            Consumer<Validator.AnyOfOptions<String, Validator.Builder<String>>> options = choices -> choices
                    .option(rules -> {
                    });
            if (overload == 0) {
                builder.anyOf(code, "Explicit message", options);
            } else {
                builder.anyOf(code, options);
            }
            builder.build();
        });
    }

    @Test
    void givenNullAnyOfMessageWhenConfiguringThenRejectsNoLaterThanBuild() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(String.class)
                        .anyOf("choice.invalid", null, choices -> choices.option(rules -> {
                        }))
                        .build()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { " choice.invalid ", "\u2003choice.invalid\u3000", "choice invalid", "#.choice[0]",
            "\u00A0" })
    void givenNonblankAnyOfCodeWhenEveryOptionFailsThenPreservesItsExactTextWithoutChangingThePath(String code) {
        Validator<String> rich = Validator.builder(String.class)
                .anyOf(code, "Explicit message", choices -> choices.option(rules -> rules.rule(value -> false)))
                .build();
        Validator<String> coded = Validator.builder(String.class)
                .anyOf(code, choices -> choices.option(rules -> rules.rule(value -> false)))
                .build();

        assertEquals("Explicit message", assertSingleErrorAt(rich.validate(null), "#", code).getMessage());
        assertEquals(
                "At least one alternative must be satisfied",
                assertSingleErrorAt(coded.validate(null), "#", code).getMessage()
        );
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = { " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" })
    void givenExplicitBlankAnyOfMessageWhenAllOptionsFailThenPreservesItExactly(String message) {
        Validator<String> validator = Validator.builder(String.class)
                .anyOf("choice.invalid", message, choices -> choices.option(rules -> rules.rule(value -> false)))
                .build();

        assertEquals(message, assertSingleErrorAt(validator.validate(null), "#", "choice.invalid").getMessage());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenEmptyOptionWhenValidatingThenAnyOfSucceedsWithAnImmutableEmptyResult(int overload) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        registerAnyOf(builder, overload, choices -> choices.option(rules -> {
        }));

        List<ValidationError> errors = builder.build().validate(null);

        assertTrue(errors.isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> errors.add(new ValidationError("#", "extra", "Extra")));
    }

    @Test
    void givenAnyOfAndOptionConsumersWhenRegisteringThenConfiguresEachOnceAndReturnsTheSameOptionsBuilder() {
        AtomicInteger outerConfigurations = new AtomicInteger();
        AtomicInteger optionConfigurations = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        List<Validator.Builder<String>> received = new ArrayList<>();
        Validator.Builder<String> parent = Validator.builder(String.class);

        parent.anyOf(choices -> {
            outerConfigurations.incrementAndGet();
            for (int index = 0; index < 3; index++) {
                assertSame(choices, choices.option(rules -> {
                    optionConfigurations.incrementAndGet();
                    received.add(rules);
                    rules.rule(value -> {
                        evaluations.incrementAndGet();
                        return false;
                    });
                }));
            }
        });

        assertEquals(1, outerConfigurations.get());
        assertEquals(3, optionConfigurations.get());
        assertEquals(3, received.size());
        assertNotSame(parent, received.get(0));
        assertNotSame(received.get(0), received.get(1));
        assertNotSame(received.get(1), received.get(2));
        assertNotSame(received.get(0), received.get(2));
        Validator<String> first = parent.build();
        Validator<String> second = parent.build();
        assertEquals(0, evaluations.get());
        assertEquals(1, first.validate(null).size());
        assertEquals(1, second.validate("value").size());
        assertEquals(6, evaluations.get());
        assertEquals(1, outerConfigurations.get());
        assertEquals(3, optionConfigurations.get());
    }

    @Test
    void givenEarlierPassingOptionWhenRegisteringLaterOptionsThenStillExecutesEveryConfigurationCallback() {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger laterEvaluations = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(choices -> choices.option(rules -> {
                    configurations.incrementAndGet();
                }).option(rules -> {
                    configurations.incrementAndGet();
                    rules.rule(value -> {
                        laterEvaluations.incrementAndGet();
                        return false;
                    });
                }))
                .build();

        assertEquals(2, configurations.get());
        assertTrue(validator.validate(null).isEmpty());
        assertEquals(0, laterEvaluations.get());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenNullOptionAfterAPassingOptionWhenConfiguringThenRejectsEvenThoughRuntimeWouldNeverReachIt(int overload) {
        assertThrows(
                RuntimeException.class,
                () -> registerAnyOf(
                        Validator.builder(String.class),
                        overload,
                        choices -> choices.option(rules -> {
                        }).option(null)
                ).build()
        );
    }

    @Test
    void givenThrowingAnyOfConfigurationCallbackWhenRegisteringThenPropagatesTheOriginalException() {
        IllegalStateException failure = new IllegalStateException("Invalid alternatives configuration");

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> Validator.builder(String.class)
                                .anyOf(choices -> {
                                    throw failure;
                                })
                )
        );
    }

    @Test
    void givenThrowingUnreachableOptionConsumerWhenRegisteringThenPropagatesItsConfigurationExceptionImmediately() {
        IllegalArgumentException failure = new IllegalArgumentException("Invalid option configuration");

        assertSame(
                failure,
                assertThrows(
                        IllegalArgumentException.class,
                        () -> Validator.builder(String.class)
                                .anyOf(choices -> choices.option(rules -> {
                                }).option(rules -> {
                                    throw failure;
                                }))
                )
        );
    }

    @Test
    void givenConfigurationCallbackThrowsJvmErrorWhenRegisteringThenPropagatesTheOriginalError() {
        AssertionError failure = new AssertionError("Configuration failed");

        assertSame(
                failure,
                assertThrows(
                        AssertionError.class,
                        () -> Validator.builder(String.class)
                                .anyOf(choices -> choices.option(rules -> {
                                    throw failure;
                                }))
                )
        );
    }

    @Test
    void givenInvalidRuleInAnUnreachableOptionWhenConfiguringThenRejectsItRatherThanDeferringToRuntime() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(String.class)
                        .anyOf(choices -> choices.option(rules -> {
                        }).option(rules -> rules.rule(" ", value -> true)))
                        .build()
        );
    }

    @Test
    void givenZeroOptionAnyOfInsideAFalseGuardWhenConfiguringThenStillRejectsInvalidConfiguration() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(String.class)
                        .onlyIf(value -> false, rules -> rules.anyOf(choices -> {
                        }))
                        .build()
        );
    }

    @Test
    void givenNestedZeroOptionAnyOfInAnUnreachableOptionWhenConfiguringThenStillRejectsIt() {
        assertThrows(
                RuntimeException.class,
                () -> Validator.builder(String.class)
                        .anyOf(choices -> choices.option(rules -> {
                        }).option(rules -> rules.anyOf(nested -> {
                        })))
                        .build()
        );
    }

    @Test
    void givenSupertypeConsumersAndValidatorsWhenConfiguringOptionsThenPreservesTheCurrentNodeTypeAndPecsCompatibility() {
        AtomicInteger observed = new AtomicInteger();
        Consumer<Object> broadConsumer = value -> {
            assertNotNull(value);
            observed.incrementAndGet();
        };
        Consumer<? super Validator.Builder<Person>> personRules = broadConsumer;
        Consumer<Object> broadOptions = value -> {
            assertTrue(value instanceof Validator.AnyOfOptions<?, ?>);
            ((Validator.AnyOfOptions<?, ?>) value).option(broadConsumer);
        };
        Consumer<? super Validator.AnyOfOptions<Person, Validator.Builder<Person>>> personOptions = broadOptions;
        Validator<Object> shared = Validator.builder(Object.class).rule(Objects::nonNull).build();
        Predicate<Person> named = person -> person != null && "Ada".equals(person.getName());
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf("rich", "Rich message", personOptions)
                .anyOf("coded", personOptions)
                .anyOf(personOptions)
                .anyOf(
                        choices -> choices.option(personRules)
                                .option(
                                        rules -> rules
                                                .include(shared)
                                                .rule(named)
                                                .field("name", Person::getName, name -> name.notNull())
                                )
                )
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertEquals(4, observed.get());
    }

    @Test
    void givenRetainedOptionBuilderWhenEditedBeforeAndAfterOuterBuildThenEachTemplateSnapshotsItsCurrentRules() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<String> parent = Validator.builder(String.class)
                .anyOf(choices -> choices.option(rules -> {
                    configurations.incrementAndGet();
                    retained.set(rules);
                    rules.rule("initial", value -> false);
                }));
        assertNotNull(retained.get());
        retained.get().rule("before.build", value -> false);
        Validator<String> first = parent.build();
        retained.get().rule("after.build", value -> false);
        Validator<String> second = parent.build();

        assertErrorsAt(
                anyOfOptionErrors(assertSingleErrorAt(first.validate(null), "#", "anyOf.unsatisfied"), 0),
                "# [initial]",
                "# [before.build]"
        );
        assertErrorsAt(
                anyOfOptionErrors(assertSingleErrorAt(second.validate(null), "#", "anyOf.unsatisfied"), 0),
                "# [initial]",
                "# [before.build]",
                "# [after.build]"
        );
        assertEquals(1, configurations.get());
    }

    @Test
    void givenRetainedOptionsBuilderWhenAddingOptionsAcrossBuildsThenEarlierTemplatesKeepTheirOwnOptionSnapshots() {
        AtomicReference<Validator.AnyOfOptions<String, Validator.Builder<String>>> retained = new AtomicReference<>();
        Validator.Builder<String> parent = Validator.builder(String.class).anyOf(choices -> {
            retained.set(choices);
            choices.option(rules -> rules.rule("first", value -> false));
        });
        assertNotNull(retained.get());
        retained.get().option(rules -> rules.rule("second", value -> false));
        Validator<String> first = parent.build();
        retained.get().option(rules -> rules.rule("third", value -> false));
        Validator<String> second = parent.build();
        retained.get().option(rules -> {
        });
        Validator<String> third = parent.build();

        assertAnyOfOptionIndexes(assertSingleErrorAt(first.validate(null), "#", "anyOf.unsatisfied"), 0, 1);
        assertAnyOfOptionIndexes(assertSingleErrorAt(second.validate(null), "#", "anyOf.unsatisfied"), 0, 1, 2);
        assertTrue(third.validate(null).isEmpty());
        assertAnyOfOptionIndexes(assertSingleErrorAt(first.validate(null), "#", "anyOf.unsatisfied"), 0, 1);
    }

    @Test
    void givenInitiallyEmptyOptionWhenItsBuilderChangesAfterBuildThenOnlyLaterTemplatesSeeTheAddedRule() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        Validator.Builder<String> parent = Validator.builder(String.class)
                .anyOf(choices -> choices.option(retained::set));
        assertNotNull(retained.get());
        Validator<String> emptySnapshot = parent.build();
        retained.get().rule(value -> false);
        Validator<String> failingSnapshot = parent.build();

        assertTrue(emptySnapshot.validate(null).isEmpty());
        assertSingleErrorAt(failingSnapshot.validate(null), "#", "anyOf.unsatisfied");
        assertTrue(emptySnapshot.validate("again").isEmpty());
    }

    @Test
    void givenRetainedNestedFieldAndGuardBuildersInsideAnOptionWhenBuildingThenRecursivelySnapshotsTheirLatestRules() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        AtomicInteger configurations = new AtomicInteger();
        Validator.Builder<Person> parent = Validator.builder(Person.class).anyOf(choices -> choices.option(rules -> {
            configurations.incrementAndGet();
            rules.field("name", Person::getName, name -> {
                configurations.incrementAndGet();
                name.onlyIf(value -> true, guarded -> {
                    configurations.incrementAndGet();
                    retained.set(guarded);
                    guarded.rule("initial", value -> false);
                });
            });
        }));
        assertNotNull(retained.get());
        retained.get().rule("before.build", value -> false);
        Validator<Person> first = parent.build();
        retained.get().rule("after.build", value -> false);
        Validator<Person> second = parent.build();

        assertErrorsAt(
                anyOfOptionErrors(assertSingleErrorAt(first.validate(new Person()), "#", "anyOf.unsatisfied"), 0),
                "#.name [initial]",
                "#.name [before.build]"
        );
        assertErrorsAt(
                anyOfOptionErrors(assertSingleErrorAt(second.validate(new Person()), "#", "anyOf.unsatisfied"), 0),
                "#.name [initial]",
                "#.name [before.build]",
                "#.name [after.build]"
        );
        assertEquals(3, configurations.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("orderedAnyOfOutcomes")
    void givenOrderedOptionOutcomesWhenValidatingThenStopsOnlyAtTheFirstSuccessAndPreservesEveryFailedOptionInDiagnostics(
            String scenario,
            List<String> outcomes
    ) {
        List<Integer> evaluated = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf("choice.invalid", "Choose a valid alternative", choices -> {
                    for (int index = 0; index < outcomes.size(); index++) {
                        final int optionIndex = index;
                        choices.option(rules -> rules.rule("option." + optionIndex, "Option " + optionIndex, value -> {
                            evaluated.add(optionIndex);
                            if ("runtime".equals(outcomes.get(optionIndex))) {
                                throw new IllegalStateException("Broken option " + optionIndex);
                            }
                            return "pass".equals(outcomes.get(optionIndex));
                        }));
                    }
                })
                .build();

        List<ValidationError> errors = validator.validate(null);
        List<Integer> expectedEvaluations = new ArrayList<>();
        String result = "fail";
        for (int index = 0; index < outcomes.size(); index++) {
            expectedEvaluations.add(index);
            result = outcomes.get(index);
            if ("pass".equals(result)) {
                break;
            }
        }
        assertEquals(expectedEvaluations, evaluated);
        if ("pass".equals(result)) {
            assertTrue(errors.isEmpty(), "A successful option must discard earlier failed-option diagnostics");
        } else {
            ValidationError error = assertSingleErrorAt(
                    errors,
                    "#",
                    "choice.invalid"
            );
            int[] indexes = new int[expectedEvaluations.size()];
            for (int index = 0; index < indexes.length; index++) {
                indexes[index] = index;
            }
            assertAnyOfOptionIndexes(error, indexes);
            for (int index = 0; index < indexes.length; index++) {
                List<ValidationError> branch = anyOfOptionErrors(error, index);
                assertEquals(1, branch.size());
                if ("runtime".equals(outcomes.get(index))) {
                    assertSingleErrorAt(branch, "#", "validation.executionFailed");
                    assertExceptionDetails(branch.get(0), IllegalStateException.class, "Broken option " + index);
                } else {
                    assertAddedMetadata(
                            branch.get(0),
                            "#",
                            "option." + index,
                            "Option " + index,
                            Collections.emptyMap()
                    );
                }
            }
            assertEquals("Choose a valid alternative", error.getMessage());
            assertAnyOfDiagnosticsImmutable(error);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "pass", "fail", "runtime" })
    void givenIndependentRulesAroundAnyOfWhenItPassesOrFailsThenStillCollectsEveryIndependentFailure(String outcome) {
        AtomicInteger independentEvaluations = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .rule("before", value -> {
                    independentEvaluations.incrementAndGet();
                    return false;
                })
                .anyOf(choices -> choices.option(rules -> rules.rule(value -> {
                    if ("runtime".equals(outcome)) {
                        throw new IllegalStateException("Broken option");
                    }
                    return "pass".equals(outcome);
                })))
                .rule("after", value -> {
                    independentEvaluations.incrementAndGet();
                    return false;
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(2, independentEvaluations.get());
        if ("pass".equals(outcome)) {
            assertErrorsAt(errors, "# [before]", "# [after]");
        } else {
            assertErrorsAt(
                    errors,
                    "# [before]",
                    "# [after]",
                    "# [anyOf.unsatisfied]"
            );
        }
    }

    @Test
    void givenAnOptionWithOrdinaryAndExecutionFailuresWhenALaterOptionPassesThenEvaluatesItsIndependentRulesAndReturnsSuccess() {
        AtomicInteger evaluations = new AtomicInteger();
        AtomicInteger laterOptions = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        "choice.invalid",
                        "Outer ordinary message",
                        choices -> choices.option(
                                rules -> rules
                                        .rule("first.invalid", "First failure", value -> {
                                            evaluations.incrementAndGet();
                                            return false;
                                        })
                                        .rule(value -> {
                                            evaluations.incrementAndGet();
                                            throw new IllegalStateException("Broken independent rule");
                                        })
                                        .rule("last.invalid", "Last failure", value -> {
                                            evaluations.incrementAndGet();
                                            return false;
                                        })
                        )
                                .option(rules -> rules.rule(value -> {
                                    laterOptions.incrementAndGet();
                                    return true;
                                }))
                )
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertEquals(3, evaluations.get());
        assertEquals(1, laterOptions.get());
        assertTrue(errors.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenAnyOfMetadataOverridesWhenAnOptionThrowsAndNonePassThenKeepsOuterMetadataAndDiagnosticExecutionDetails(
            int overload
    ) {
        Validator.Builder<String> builder = Validator.builder(String.class);
        registerAnyOf(builder, overload, choices -> choices.option(rules -> rules.rule(value -> {
            throw new IllegalArgumentException("Execution failed");
        })));

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(builder.build(), true, null),
                "#.name",
                overload == 2 ? "anyOf.unsatisfied" : "choice.invalid"
        );

        assertEquals(
                overload == 0 ? "Choose a valid alternative" : "At least one alternative must be satisfied",
                error.getMessage()
        );
        assertAnyOfOptionIndexes(error, 0);
        ValidationError diagnostic = assertSingleErrorAt(
                anyOfOptionErrors(error, 0),
                "#.name",
                "validation.executionFailed"
        );
        assertExceptionDetails(diagnostic, IllegalArgumentException.class, "Execution failed");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("anyOfExecutionSources")
    void givenExecutionFailureFromAComposedOptionWhenALaterOptionPassesThenAttemptsItAndReturnsSuccess(
            String source,
            Consumer<Validator.Builder<Person>> failingRules,
            String diagnosticPath,
            String failureMessage
    ) {
        AtomicInteger later = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .anyOf(choices -> choices.option(failingRules).option(rules -> rules.rule(person -> {
                    later.incrementAndGet();
                    return true;
                })))
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("person", person -> person, node -> node.include(shared))
                .build();

        assertTrue(parent.validate(new Person()).isEmpty());
        assertEquals(1, later.get());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("anyOfExecutionSources")
    void givenExecutionFailureFromAComposedOptionWhenNoOptionPassesThenKeepsItsResolvedPathAndMessageInsideDiagnostics(
            String source,
            Consumer<Validator.Builder<Person>> failingRules,
            String diagnosticPath,
            String failureMessage
    ) {
        AtomicInteger later = new AtomicInteger();
        Validator<Person> shared = Validator.builder(Person.class)
                .anyOf(choices -> choices.option(failingRules).option(rules -> rules.rule(person -> {
                    later.incrementAndGet();
                    return false;
                })))
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field("person", person -> person, node -> node.include(shared))
                .build();

        ValidationError error = assertSingleErrorAt(parent.validate(new Person()), "#.person", "anyOf.unsatisfied");

        assertEquals(1, later.get());
        assertEquals("At least one alternative must be satisfied", error.getMessage());
        assertAnyOfOptionIndexes(error, 0, 1);
        ValidationError diagnostic = assertSingleErrorAt(
                anyOfOptionErrors(error, 0),
                "#.person" + diagnosticPath,
                "validation.executionFailed"
        );
        assertExceptionDetails(diagnostic, IllegalStateException.class, failureMessage);
        assertErrorsAt(anyOfOptionErrors(error, 1), "#.person [rule.unsatisfied]");
        assertAnyOfDiagnosticsImmutable(error);
    }

    @Test
    void givenAnonymousRuntimeExceptionInAnOptionWhenNoOptionPassesThenPreservesItsBinaryClassNameOnlyInDiagnostics() {
        RuntimeException failure = new RuntimeException("Anonymous option failure") {
            private static final long serialVersionUID = 1L;
        };
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices.option(
                                rules -> rules
                                        .rule(value -> {
                                            throw failure;
                                        })
                        )
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "anyOf.unsatisfied");

        assertEquals("At least one alternative must be satisfied", error.getMessage());
        ValidationError diagnostic = assertSingleErrorAt(
                anyOfOptionErrors(error, 0),
                "#",
                "validation.executionFailed"
        );
        assertExceptionDetails(diagnostic, failure.getClass(), "Anonymous option failure");
    }

    @Test
    void givenOptionExceptionWhoseMessageAccessorThrowsWhenValidatingThenReportsTheOriginalExceptionAndContinuesIndependentRules() {
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices.option(
                                rules -> rules
                                        .rule(value -> {
                                            throw new ThrowingMessageException();
                                        })
                        )
                )
                .rule("independent", value -> false)
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [anyOf.unsatisfied]", "# [independent]");
        ValidationError error = errors.stream()
                .filter(item -> "anyOf.unsatisfied".equals(item.getCode()))
                .findFirst()
                .get();
        assertEquals("At least one alternative must be satisfied", error.getMessage());
        ValidationError diagnostic = assertSingleErrorAt(
                anyOfOptionErrors(error, 0),
                "#",
                "validation.executionFailed"
        );
        assertExceptionDetails(diagnostic, ThrowingMessageException.class, null);
    }

    @Test
    void givenJvmErrorInAnOptionWhenValidatingThenPropagatesItWithoutEvaluatingLaterOptions() {
        AssertionError failure = new AssertionError("Fatal option failure");
        AtomicInteger later = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(choices -> choices.option(rules -> rules.rule(value -> {
                    throw failure;
                })).option(rules -> rules.rule(value -> {
                    later.incrementAndGet();
                    return true;
                })))
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(null)));
        assertEquals(0, later.get());
    }

    @Test
    void givenCustomOptionReportsThenThrowsWhenValidatingThenRetainsItsReportsOnlyInDiagnosticsAndExpiresEverySinkView() {
        AtomicReference<Validator.ErrorSink> root = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> target = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(choices -> choices.option(rules -> rules.custom((value, errors) -> {
                    root.set(errors);
                    Validator.ErrorSink child = errors.field("lines").atIndex(2).field("sku");
                    target.set(child);
                    child.add("sku.invalid", "Invalid SKU", Collections.singletonMap("min", 3));
                    throw new IllegalStateException("Broken custom option");
                })))
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, true, null),
                "#.name",
                "anyOf.unsatisfied"
        );

        assertErrorsAt(
                anyOfOptionErrors(error, 0),
                "#.name.lines[2].sku [sku.invalid]",
                "#.name [validation.executionFailed]"
        );
        ValidationError report = anyOfOptionErrors(error, 0).stream()
                .filter(item -> "sku.invalid".equals(item.getCode()))
                .findFirst()
                .get();
        assertAddedMetadata(
                report,
                "#.name.lines[2].sku",
                "sku.invalid",
                "Invalid SKU",
                Collections.singletonMap("min", 3)
        );
        assertExpiredSinkOperations(root.get());
        assertExpiredSinkOperations(target.get());
    }

    @Test
    void givenCustomOptionReportsThenThrowsWhenALaterOptionRunsThenItsCapturedSinksAreAlreadyExpiredAndSuccessDiscardsAllReports() {
        AtomicReference<Validator.ErrorSink> root = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> target = new AtomicReference<>();
        AtomicInteger fallback = new AtomicInteger();
        AtomicInteger unvisited = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.custom((value, errors) -> {
                                    root.set(errors);
                                    target.set(errors.field("child").atIndex(1));
                                    target.get().add("discarded");
                                    throw new IllegalStateException("Failed custom option");
                                }))
                                .option(rules -> rules.custom((value, errors) -> {
                                    fallback.incrementAndGet();
                                    assertExpiredSinkOperations(root.get());
                                    assertExpiredSinkOperations(target.get());
                                }))
                                .option(rules -> rules.rule(value -> {
                                    unvisited.incrementAndGet();
                                    return false;
                                }))
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(1, fallback.get());
        assertEquals(0, unvisited.get());
        assertExpiredSinkOperations(root.get());
        assertExpiredSinkOperations(target.get());
    }

    @Test
    void givenCustomOptionThrowsJvmErrorWhenValidatingThenStillExpiresItsRootAndDerivedTargets() {
        AtomicReference<Validator.ErrorSink> root = new AtomicReference<>();
        AtomicReference<Validator.ErrorSink> target = new AtomicReference<>();
        AssertionError failure = new AssertionError("Fatal custom failure");
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices.option(
                                rules -> rules
                                        .custom((value, errors) -> {
                                            root.set(errors);
                                            target.set(errors.field("child"));
                                            throw failure;
                                        })
                        )
                )
                .build();

        assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(null)));
        assertExpiredSinkOperations(root.get());
        assertExpiredSinkOperations(target.get());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "valid" })
    void givenNullableCurrentNodeWhenAllOptionsFailThenEachOptionReceivesTheExactSameValue(String input) {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.rule(value -> {
                                    assertSame(input, value);
                                    evaluations.incrementAndGet();
                                    return false;
                                }))
                                .option(rules -> rules.rule(value -> {
                                    assertSame(input, value);
                                    evaluations.incrementAndGet();
                                    return false;
                                }))
                )
                .build();

        ValidationError error = assertSingleErrorAt(
                validateAtRootOrNameField(validator, true, input),
                "#.name",
                "anyOf.unsatisfied"
        );

        assertEquals(2, evaluations.get());
        assertAnyOfOptionIndexes(error, 0, 1);
        assertErrorsAt(anyOfOptionErrors(error, 0), "#.name [rule.unsatisfied]");
        assertErrorsAt(anyOfOptionErrors(error, 1), "#.name [rule.unsatisfied]");
    }

    @Test
    void givenNullRootAndNullAwareOptionsWhenValidatingThenAnOrdinaryNotNullFailureCanBeSatisfiedByALaterOption() {
        AtomicInteger fallback = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.notNull())
                                .option(rules -> rules.rule(value -> {
                                    fallback.incrementAndGet();
                                    return value == null;
                                }))
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(1, fallback.get());
    }

    @Test
    void givenNullSensitiveOptionOnANullRootWhenALaterOptionPassesThenDiscardsTheExecutionFailureAndReturnsSuccess() {
        AtomicInteger fallback = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.rule(value -> !value.isEmpty()))
                                .option(rules -> rules.rule(value -> {
                                    fallback.incrementAndGet();
                                    return true;
                                }))
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(1, fallback.get());
    }

    @Test
    void givenSkippedFieldTraversalInAnOptionWhenALaterOptionPassesThenTreatsTheSkipAsAnOrdinaryOptionFailure() {
        AtomicInteger fallback = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        choices -> choices
                                .option(
                                        rules -> rules
                                                .field("address", Person::getAddress, address -> address.notNull())
                                )
                                .option(rules -> rules.rule(person -> {
                                    fallback.incrementAndGet();
                                    return person == null;
                                }))
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(1, fallback.get());
    }

    @Test
    void givenSkippedFieldTraversalAndNoPassingAlternativeWhenValidatingThenReturnsOrdinaryAnyOfFailureWithTheSkippedPath() {
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        choices -> choices
                                .option(
                                        rules -> rules
                                                .field("address", Person::getAddress, address -> address.notNull())
                                )
                                .option(rules -> rules.notNull())
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "anyOf.unsatisfied");

        assertAnyOfOptionIndexes(error, 0, 1);
        assertErrorsAt(anyOfOptionErrors(error, 0), "#.address [validation.skipped]");
        assertErrorsAt(anyOfOptionErrors(error, 1), "# [notNull]");
    }

    @Test
    void givenAnyOfInsideAFieldWhenTheParentIsNullThenReportsOnlyTheBlockedFieldWithoutEvaluatingOptions() {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.anyOf(
                                choices -> choices.option(
                                        rules -> rules
                                                .rule(value -> {
                                                    evaluations.incrementAndGet();
                                                    return false;
                                                })
                                )
                        )
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#.address", "validation.skipped");

        assertEquals(0, evaluations.get());
        assertEmptyImmutableAttributes(error);
    }

    @Test
    void givenExtractedNullFieldWhenOptionsAreNullAwareThenValidatesTheNullNodeWithoutTreatingItAsBlockedTraversal() {
        AtomicReference<Address> seen = new AtomicReference<>();
        AtomicInteger fallback = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .field(
                        "address",
                        Person::getAddress,
                        address -> address.anyOf(
                                choices -> choices
                                        .option(rules -> rules.notNull())
                                        .option(rules -> rules.rule(value -> {
                                            seen.set(value);
                                            fallback.incrementAndGet();
                                            return value == null;
                                        }))
                        )
                )
                .build();

        assertTrue(validator.validate(new Person()).isEmpty());
        assertEquals(1, fallback.get());
        assertNull(seen.get());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenAnyOfInsideOnlyIfWhenValidatingThenTheGuardControlsRuntimeWithoutSuppressingConfiguration(
            boolean active
    ) {
        AtomicInteger configurations = new AtomicInteger();
        AtomicInteger evaluations = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .onlyIf(value -> active, guarded -> guarded.anyOf(choices -> choices.option(rules -> {
                    configurations.incrementAndGet();
                    rules.rule(value -> {
                        evaluations.incrementAndGet();
                        return false;
                    });
                })))
                .build();

        List<ValidationError> errors = validateAtRootOrNameField(validator, true, null);

        assertEquals(1, configurations.get());
        assertEquals(active ? 1 : 0, evaluations.get());
        if (active) {
            assertSingleErrorAt(errors, "#.name", "anyOf.unsatisfied");
        } else {
            assertTrue(errors.isEmpty());
        }
    }

    @Test
    void givenAnOptionWithOnlyAFalseGuardWhenValidatingThenItsEmptyResultSatisfiesAnyOfAndStopsLaterOptions() {
        AtomicInteger guarded = new AtomicInteger();
        AtomicInteger later = new AtomicInteger();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.rule(value -> false))
                                .option(rules -> rules.onlyIf(value -> false, block -> block.rule(value -> {
                                    guarded.incrementAndGet();
                                    return false;
                                })))
                                .option(rules -> rules.rule(value -> {
                                    later.incrementAndGet();
                                    return true;
                                }))
                )
                .build();

        assertTrue(validator.validate(null).isEmpty());
        assertEquals(0, guarded.get());
        assertEquals(0, later.get());
    }

    @Test
    void givenSeveralErrorsAndDuplicateMetadataInOneOptionWhenItFailsThenRetainsEveryDiagnosticWithoutAddingBranchErrorsToTheResult() {
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices.option(
                                rules -> rules
                                        .rule("duplicate", "Same message", value -> false)
                                        .rule("duplicate", "Same message", value -> false)
                                        .custom((value, errors) -> errors.add("duplicate", "Same message"))
                        )
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "anyOf.unsatisfied");

        assertAnyOfOptionIndexes(error, 0);
        assertErrorsAt(anyOfOptionErrors(error, 0), "# [duplicate]", "# [duplicate]", "# [duplicate]");
        anyOfOptionErrors(error, 0).forEach(
                item -> assertAddedMetadata(
                        item,
                        "#",
                        "duplicate",
                        "Same message",
                        Collections.emptyMap()
                )
        );
    }

    @Test
    void givenReusableSupertypeValidatorInAnOptionWhenIncludedAtDifferentScopesThenRebasesEachDiagnosticExactlyOnce() {
        Validator<Object> reusable = Validator.builder(Object.class)
                .custom(
                        (value, errors) -> errors.field("detail")
                                .atIndex(2)
                                .add(
                                        "detail.invalid",
                                        "Invalid detail",
                                        Collections.singletonMap("min", 3)
                                )
                )
                .build();
        Validator<String> shared = Validator.builder(String.class)
                .anyOf(choices -> choices.option(rules -> rules.include(reusable)))
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field(
                        "name",
                        Person::getName,
                        rules -> rules
                                .onlyIf(value -> true, active -> active.include(shared))
                )
                .build();

        ValidationError original = assertSingleErrorAt(shared.validate(null), "#", "anyOf.unsatisfied");
        ValidationError nested = assertSingleErrorAt(parent.validate(new Person()), "#.name", "anyOf.unsatisfied");

        assertAddedMetadata(
                anyOfOptionErrors(original, 0).get(0),
                "#.detail[2]",
                "detail.invalid",
                "Invalid detail",
                Collections.singletonMap("min", 3)
        );
        assertAddedMetadata(
                anyOfOptionErrors(nested, 0).get(0),
                "#.name.detail[2]",
                "detail.invalid",
                "Invalid detail",
                Collections.singletonMap("min", 3)
        );
        assertSingleErrorAt(reusable.validate(null), "#.detail[2]", "detail.invalid");
        assertEquals("#.detail[2]", anyOfOptionErrors(original, 0).get(0).getPath());
    }

    @Test
    void givenRepeatedUseOfTheSameFailingValidatorWhenEvaluatingOptionsThenPreservesEachOptionIndexAndReevaluatesEachUse() {
        AtomicInteger evaluations = new AtomicInteger();
        Validator<String> reusable = Validator.builder(String.class).rule("shared.invalid", value -> {
            evaluations.incrementAndGet();
            return false;
        }).build();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.include(reusable))
                                .option(rules -> rules.include(reusable))
                )
                .build();

        ValidationError error = assertSingleErrorAt(validator.validate(null), "#", "anyOf.unsatisfied");

        assertEquals(2, evaluations.get());
        assertAnyOfOptionIndexes(error, 0, 1);
        assertErrorsAt(anyOfOptionErrors(error, 0), "# [shared.invalid]");
        assertErrorsAt(anyOfOptionErrors(error, 1), "# [shared.invalid]");
    }

    @Test
    void givenMultipleAnyOfRulesAtTheSameNodeWhenBothFailThenReturnsSeparateOuterErrorsWithIndependentOptions() {
        List<Validator.AnyOfOptions<String, Validator.Builder<String>>> configured = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf("first.choice", "First choice", choices -> {
                    configured.add(choices);
                    choices.option(rules -> rules.rule("first.branch", value -> false));
                })
                .anyOf("second.choice", "Second choice", choices -> {
                    configured.add(choices);
                    choices.option(rules -> rules.rule("second.branch", value -> false));
                    choices.option(rules -> rules.rule("third.branch", value -> false));
                })
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertErrorsAt(errors, "# [first.choice]", "# [second.choice]");
        assertEquals(2, configured.size());
        assertNotSame(configured.get(0), configured.get(1));
        ValidationError first = errors.stream().filter(item -> "first.choice".equals(item.getCode())).findFirst().get();
        ValidationError second = errors.stream()
                .filter(item -> "second.choice".equals(item.getCode()))
                .findFirst()
                .get();
        assertAnyOfOptionIndexes(first, 0);
        assertAnyOfOptionIndexes(second, 0, 1);
        assertErrorsAt(anyOfOptionErrors(first, 0), "# [first.branch]");
        assertErrorsAt(anyOfOptionErrors(second, 0), "# [second.branch]");
        assertErrorsAt(anyOfOptionErrors(second, 1), "# [third.branch]");
    }

    @Test
    void givenNestedOrdinaryAnyOfFailureWhenValidatingThenKeepsNestedErrorsInsideDiagnosticsAtTheirResolvedNodePaths() {
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        "outer.invalid",
                        "Outer message",
                        choices -> choices.option(
                                rules -> rules
                                        .field(
                                                "address",
                                                Person::getAddress,
                                                address -> address.anyOf(
                                                        "inner.invalid",
                                                        "Inner message",
                                                        inner -> inner.option(
                                                                branch -> branch.field(
                                                                        "streetName",
                                                                        Address::getStreetName,
                                                                        street -> street.notNull()
                                                                )
                                                        )
                                                )
                                        )
                        )
                )
                .build();

        ValidationError outer = assertSingleErrorAt(
                validator.validate(new Person(new Address(null))),
                "#",
                "outer.invalid"
        );
        ValidationError inner = assertSingleErrorAt(anyOfOptionErrors(outer, 0), "#.address", "inner.invalid");

        assertEquals("Outer message", outer.getMessage());
        assertEquals("Inner message", inner.getMessage());
        assertAnyOfOptionIndexes(outer, 0);
        assertAnyOfOptionIndexes(inner, 0);
        assertErrorsAt(anyOfOptionErrors(inner, 0), "#.address.streetName [notNull]");
        assertAnyOfDiagnosticsImmutable(outer);
        assertAnyOfDiagnosticsImmutable(inner);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void givenNestedExecutionFailureWhenAnInnerOrOuterFallbackPassesThenReturnsSuccessAndStopsAfterThatSuccess(
            boolean innerPasses
    ) {
        AtomicInteger innerFallback = new AtomicInteger();
        AtomicInteger outerFallback = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        choices -> choices
                                .option(
                                        rules -> rules.field(
                                                "address",
                                                Person::getAddress,
                                                address -> address.anyOf(
                                                        inner -> inner
                                                                .option(
                                                                        branch -> branch.field(
                                                                                "streetName",
                                                                                Address::getStreetName,
                                                                                street -> street.rule(value -> {
                                                                                    throw new IllegalStateException(
                                                                                            "Broken nested rule"
                                                                                    );
                                                                                })
                                                                        )
                                                                )
                                                                .option(branch -> branch.rule(value -> {
                                                                    innerFallback.incrementAndGet();
                                                                    return innerPasses;
                                                                }))
                                                )
                                        )
                                )
                                .option(rules -> rules.rule(value -> {
                                    outerFallback.incrementAndGet();
                                    return true;
                                }))
                )
                .build();

        assertTrue(validator.validate(new Person(new Address("Main Street"))).isEmpty());
        assertEquals(1, innerFallback.get());
        assertEquals(innerPasses ? 0 : 1, outerFallback.get());
    }

    @Test
    void givenNestedExecutionFailureWhenNoInnerOrOuterOptionPassesThenKeepsExecutionDetailsOnlyInNestedDiagnostics() {
        AtomicInteger evaluatedFallbacks = new AtomicInteger();
        Validator<Person> validator = Validator.builder(Person.class)
                .anyOf(
                        choices -> choices
                                .option(
                                        rules -> rules.field(
                                                "address",
                                                Person::getAddress,
                                                address -> address
                                                        .anyOf(
                                                                "inner.invalid",
                                                                "Inner alternatives failed",
                                                                inner -> inner
                                                                        .option(
                                                                                branch -> branch.field(
                                                                                        "streetName",
                                                                                        Address::getStreetName,
                                                                                        street -> street.rule(value -> {
                                                                                            throw new IllegalStateException(
                                                                                                    "Broken nested rule"
                                                                                            );
                                                                                        })
                                                                                )
                                                                        )
                                                                        .option(branch -> branch.rule(value -> {
                                                                            evaluatedFallbacks.incrementAndGet();
                                                                            return false;
                                                                        }))
                                                        )
                                        )
                                )
                                .option(rules -> rules.rule(value -> {
                                    evaluatedFallbacks.incrementAndGet();
                                    return false;
                                }))
                )
                .build();

        ValidationError outer = assertSingleErrorAt(
                validator.validate(new Person(new Address("Main Street"))),
                "#",
                "anyOf.unsatisfied"
        );
        assertAnyOfOptionIndexes(outer, 0, 1);
        ValidationError inner = assertSingleErrorAt(anyOfOptionErrors(outer, 0), "#.address", "inner.invalid");

        assertEquals(2, evaluatedFallbacks.get());
        assertEquals("At least one alternative must be satisfied", outer.getMessage());
        assertEquals("Inner alternatives failed", inner.getMessage());
        assertAnyOfOptionIndexes(inner, 0, 1);
        ValidationError execution = assertSingleErrorAt(
                anyOfOptionErrors(inner, 0),
                "#.address.streetName",
                "validation.executionFailed"
        );
        assertExceptionDetails(execution, IllegalStateException.class, "Broken nested rule");
        assertErrorsAt(anyOfOptionErrors(inner, 1), "#.address [rule.unsatisfied]");
        assertErrorsAt(anyOfOptionErrors(outer, 1), "# [rule.unsatisfied]");
        assertAnyOfDiagnosticsImmutable(outer);
        assertAnyOfDiagnosticsImmutable(inner);
    }

    @Test
    void givenRetainedInnerAnyOfOptionBuilderWhenEditedAcrossOuterBuildsThenRecursivelySnapshotsNestedAlternatives() {
        AtomicReference<Validator.Builder<String>> retained = new AtomicReference<>();
        Validator.Builder<String> parent = Validator.builder(String.class)
                .anyOf(
                        choices -> choices.option(
                                rules -> rules
                                        .anyOf(inner -> inner.option(branch -> {
                                            retained.set(branch);
                                            branch.rule("initial", value -> false);
                                        }))
                        )
                );
        assertNotNull(retained.get());
        retained.get().rule("before.build", value -> false);
        Validator<String> first = parent.build();
        retained.get().rule("after.build", value -> false);
        Validator<String> second = parent.build();

        ValidationError firstInner = anyOfOptionErrors(
                assertSingleErrorAt(first.validate(null), "#", "anyOf.unsatisfied"),
                0
        )
                .get(0);
        ValidationError secondInner = anyOfOptionErrors(
                assertSingleErrorAt(second.validate(null), "#", "anyOf.unsatisfied"),
                0
        )
                .get(0);
        assertErrorsAt(anyOfOptionErrors(firstInner, 0), "# [initial]", "# [before.build]");
        assertErrorsAt(anyOfOptionErrors(secondInner, 0), "# [initial]", "# [before.build]", "# [after.build]");
    }

    @Test
    void givenMutableNestedCustomAttributesWhenAnyOfFailsThenShallowCopiesTheMapAndRetainsCallerOwnedValueReferences() {
        Map<String, Object> constraint = new LinkedHashMap<>();
        List<Object> values = new ArrayList<>();
        values.add("original");
        values.add(null);
        constraint.put("values", values);
        constraint.put("min", 3);
        Object marker = new Object();
        Map<String, Object> attributes = new HashMap<>();
        attributes.put("constraint", constraint);
        attributes.put("marker", marker);
        Validator<String> shared = Validator.builder(String.class)
                .custom((value, errors) -> errors.add("custom.invalid", "Custom message", attributes))
                .build();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.include(shared))
                )
                .build();

        ValidationError first = assertSingleErrorAt(validator.validate(null), "#", "anyOf.unsatisfied");
        ValidationError firstDiagnostic = assertSingleErrorAt(anyOfOptionErrors(first, 0), "#", "custom.invalid");

        assertEquals("Custom message", firstDiagnostic.getMessage());
        assertEquals(attributes, firstDiagnostic.getAttributes());
        assertSame(constraint, firstDiagnostic.getAttributes().get("constraint"));
        assertSame(marker, firstDiagnostic.getAttributes().get("marker"));
        assertAnyOfDiagnosticsImmutable(first);

        values.set(0, "changed");
        constraint.put("min", 9);
        attributes.put("constraint", "replacement");
        attributes.remove("marker");
        attributes.put("later", true);

        // The outer map is a snapshot. Its values remain caller-owned references.
        assertEquals(2, firstDiagnostic.getAttributes().size());
        assertSame(constraint, firstDiagnostic.getAttributes().get("constraint"));
        assertSame(marker, firstDiagnostic.getAttributes().get("marker"));
        assertSame(values, constraint.get("values"));
        assertEquals(Arrays.asList("changed", null), values);
        assertEquals(9, constraint.get("min"));
        assertFalse(firstDiagnostic.getAttributes().containsKey("later"));

        ValidationError second = assertSingleErrorAt(validator.validate("again"), "#", "anyOf.unsatisfied");
        assertAddedMetadata(anyOfOptionErrors(second, 0).get(0), "#", "custom.invalid", "Custom message", attributes);
        assertSame(constraint, firstDiagnostic.getAttributes().get("constraint"));
        assertAnyOfDiagnosticsImmutable(first);
        assertAnyOfDiagnosticsImmutable(second);
    }

    @Test
    void givenFailedOptionSinkWhenALaterOptionSucceedsThenDiscardsItsReportsButKeepsCapturedTargetsExpired() {
        AtomicReference<Validator.ErrorSink> retained = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.custom((value, errors) -> {
                                    Validator.ErrorSink target = errors.atIndex(2).field("value");
                                    retained.set(target);
                                    target.add("discarded");
                                }))
                                .option(rules -> {
                                })
                )
                .build();

        List<ValidationError> errors = validator.validate(null);

        assertTrue(errors.isEmpty());
        assertExpiredSinkOperations(retained.get());
        assertTrue(errors.isEmpty());
    }

    @Test
    void givenDifferentOutcomesAcrossCallsWhenReusingAnyOfThenDoesNotRetainEarlierDiagnosticsOrShortCircuitState() {
        List<Integer> evaluated = new ArrayList<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.rule("first", value -> {
                                    evaluated.add(0);
                                    if ("runtime".equals(value)) {
                                        throw new IllegalStateException("Broken first option");
                                    }
                                    return "first".equals(value);
                                }))
                                .option(rules -> rules.rule("second", value -> {
                                    evaluated.add(1);
                                    return "second".equals(value);
                                }))
                )
                .build();

        ValidationError ordinary = assertSingleErrorAt(validator.validate("neither"), "#", "anyOf.unsatisfied");
        assertEquals(Arrays.asList(0, 1), evaluated);
        evaluated.clear();
        assertTrue(validator.validate("first").isEmpty());
        assertEquals(Collections.singletonList(0), evaluated);
        evaluated.clear();
        ValidationError withExecution = assertSingleErrorAt(
                validator.validate("runtime"),
                "#",
                "anyOf.unsatisfied"
        );
        assertEquals(Arrays.asList(0, 1), evaluated);
        evaluated.clear();
        assertTrue(validator.validate("second").isEmpty());
        assertEquals(Arrays.asList(0, 1), evaluated);
        assertAnyOfOptionIndexes(ordinary, 0, 1);
        assertAnyOfOptionIndexes(withExecution, 0, 1);
        ValidationError execution = assertSingleErrorAt(
                anyOfOptionErrors(withExecution, 0),
                "#",
                "validation.executionFailed"
        );
        assertExceptionDetails(execution, IllegalStateException.class, "Broken first option");
        assertAnyOfDiagnosticsImmutable(ordinary);
        assertAnyOfDiagnosticsImmutable(withExecution);
    }

    @Test
    void givenReentrantValidationFromAnOptionWhenInnerAndOuterCallsFailThenKeepsTheirPathsAndDiagnosticsIndependent() {
        AtomicReference<Validator<String>> reusable = new AtomicReference<>();
        AtomicReference<List<ValidationError>> innerResults = new AtomicReference<>();
        Validator<String> validator = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.custom((value, errors) -> {
                                    if ("outer".equals(value)) {
                                        innerResults.set(reusable.get().validate("inner"));
                                    }
                                    errors.field("detail")
                                            .add(
                                                    "custom.invalid",
                                                    "Invalid detail",
                                                    Collections.singletonMap("value", value)
                                            );
                                }))
                                .option(rules -> rules.rule(value -> false))
                )
                .build();
        reusable.set(validator);

        ValidationError outer = assertSingleErrorAt(
                validateAtRootOrNameField(validator, true, "outer"),
                "#.name",
                "anyOf.unsatisfied"
        );
        assertNotNull(innerResults.get());
        ValidationError inner = assertSingleErrorAt(innerResults.get(), "#", "anyOf.unsatisfied");

        assertAnyOfOptionIndexes(outer, 0, 1);
        assertAnyOfOptionIndexes(inner, 0, 1);
        assertAddedMetadata(
                anyOfOptionErrors(outer, 0).get(0),
                "#.name.detail",
                "custom.invalid",
                "Invalid detail",
                Collections.singletonMap("value", "outer")
        );
        assertAddedMetadata(
                anyOfOptionErrors(inner, 0).get(0),
                "#.detail",
                "custom.invalid",
                "Invalid detail",
                Collections.singletonMap("value", "inner")
        );
        assertAnyOfDiagnosticsImmutable(outer);
        assertAnyOfDiagnosticsImmutable(inner);
    }

    @Test
    void givenSharedAnyOfWithDifferentOutcomesWhenValidatingConcurrentlyThenKeepsPathsDiagnosticsAndShortCircuitStatePerCall()
            throws Exception {
        List<Person> inputs = Arrays.asList(
                new Person("pass", null, 18, Collections.emptyList()),
                new Person("bad", null, 18, Collections.emptyList()),
                new Person("runtime", null, 18, Collections.emptyList()),
                new Person(null, null, 18, Collections.emptyList())
        );
        String[][] expected = { {}, { "#.name [anyOf.unsatisfied]" }, { "#.name [anyOf.unsatisfied]" },
                { "#.name [anyOf.unsatisfied]" } };
        CyclicBarrier barrier = new CyclicBarrier(inputs.size());
        Validator<String> shared = Validator.builder(String.class)
                .anyOf(
                        choices -> choices
                                .option(rules -> rules.custom((value, errors) -> {
                                    awaitConcurrentValidation(barrier);
                                    errors.field("detail")
                                            .add(
                                                    "first.invalid",
                                                    "First option failed",
                                                    Collections
                                                            .singletonMap("length", value == null ? -1 : value.length())
                                            );
                                }))
                                .option(rules -> rules.rule(value -> {
                                    if ("runtime".equals(value)) {
                                        throw new IllegalStateException("Concurrent option failure");
                                    }
                                    return "pass".equals(value);
                                }))
                                .option(rules -> rules.rule(value -> false))
                )
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                })
                .build();
        Validator<Person> parent = Validator.builder(Person.class)
                .field(
                        "name",
                        Person::getName,
                        name -> name.include(shared)
                )
                .build();

        assertConcurrentResults(parent, inputs, expected, (person, errors) -> {
            if (!"pass".equals(person.getName())) {
                ValidationError error = errors.get(0);
                assertAnyOfOptionIndexes(error, 0, 1, 2);
                if ("runtime".equals(person.getName())) {
                    ValidationError execution = assertSingleErrorAt(
                            anyOfOptionErrors(error, 1),
                            "#.name",
                            "validation.executionFailed"
                    );
                    assertExceptionDetails(execution, IllegalStateException.class, "Concurrent option failure");
                }
                assertAddedMetadata(
                        anyOfOptionErrors(error, 0).get(0),
                        "#.name.detail",
                        "first.invalid",
                        "First option failed",
                        Collections.singletonMap("length", person.getName() == null ? -1 : person.getName().length())
                );
                assertAnyOfDiagnosticsImmutable(error);
            }
        });
    }

    // ValidationError: constructor metadata guarantees.

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" })
    void givenNullOrBlankPathWhenCreatingValidationErrorThenRejectsInvalidMetadata(String path) {
        assertThrows(
                RuntimeException.class,
                () -> new ValidationError(path, "person.required", "Person is required")
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" })
    void givenNullOrBlankCodeWhenCreatingValidationErrorThenRejectsInvalidMetadata(String code) {
        assertThrows(
                RuntimeException.class,
                () -> new ValidationError("#", code, "Person is required")
        );
    }

    @Test
    void givenNullMessageWhenCreatingValidationErrorThenRejectsInvalidMetadata() {
        assertThrows(
                RuntimeException.class,
                () -> new ValidationError("#", "person.required", null)
        );
    }

    @ParameterizedTest
    @EmptySource
    @ValueSource(strings = { "   ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" })
    void givenBlankMessageWhenCreatingValidationErrorThenPreservesExplicitMessage(String message) {
        ValidationError error = new ValidationError("#", "person.required", message);

        assertEquals(message, error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = { "#", "#.address", "#.lines[0].sku", "#.contacts[1].value.number" })
    void givenValidRootOrNestedPathWhenCreatingValidationErrorThenPreservesAllMetadata(String path) {
        ValidationError error = new ValidationError(path, "value.invalid", "Value is invalid");

        assertAll(
                () -> assertEquals(path, error.getPath()),
                () -> assertEquals("value.invalid", error.getCode()),
                () -> assertEquals("Value is invalid", error.getMessage())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "#. postalAddress ", "#.\u2003postalAddress\u3000", "#.postal address" })
    void givenNonblankPathContainingWhitespaceWhenCreatingValidationErrorThenPreservesExactPath(String path) {
        ValidationError error = new ValidationError(path, "address.invalid", "Address is invalid");

        assertEquals(path, error.getPath());
    }

    @ParameterizedTest
    @ValueSource(strings = { " person.required ", "\u2003person.required\u3000", "person required" })
    void givenNonblankCodeContainingWhitespaceWhenCreatingValidationErrorThenPreservesExactCode(String code) {
        ValidationError error = new ValidationError("#", code, "Person is required");

        assertEquals(code, error.getCode());
    }

    private static <T, B extends Validator.NodeBuilder<T, B>> B registerAnyOf(
            B builder,
            int overload,
            Consumer<? super Validator.AnyOfOptions<T, B>> options
    ) {
        if (overload == 0) {
            return builder.anyOf("choice.invalid", "Choose a valid alternative", options);
        }
        if (overload == 1) {
            return builder.anyOf("choice.invalid", options);
        }
        if (overload == 2) {
            return builder.anyOf(options);
        }
        throw new AssertionError("Unknown anyOf overload: " + overload);
    }

    private static Stream<Arguments> invalidAnyOfCodes() {
        List<Arguments> cases = new ArrayList<>();
        String[] codes = { null, "", " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" };
        for (int overload = 0; overload < 2; overload++) {
            for (String code : codes) {
                cases.add(Arguments.of(overload, code));
            }
        }
        return cases.stream();
    }

    private static Stream<Arguments> orderedAnyOfOutcomes() {
        List<Arguments> cases = new ArrayList<>();
        String[] outcomes = { "fail", "pass", "runtime" };
        for (String first : outcomes) {
            cases.add(Arguments.of(first, Collections.singletonList(first)));
            for (String second : outcomes) {
                for (String third : outcomes) {
                    List<String> sequence = Arrays.asList(first, second, third);
                    cases.add(Arguments.of(String.join(" -> ", sequence), sequence));
                }
            }
        }
        return cases.stream();
    }

    private static Stream<Arguments> anyOfExecutionSources() {
        Consumer<Validator.Builder<Person>> predicate = rules -> rules.rule(person -> {
            throw new IllegalStateException("Broken predicate");
        });
        Consumer<Validator.Builder<Person>> extractor = rules -> rules.field("address", person -> {
            throw new IllegalStateException("Broken extractor");
        }, address -> address.notNull());
        Consumer<Validator.Builder<Person>> guard = rules -> rules.onlyIf(person -> {
            throw new IllegalStateException("Broken guard");
        }, guarded -> guarded.notNull());
        Consumer<Validator.Builder<Person>> custom = rules -> rules.custom((person, errors) -> {
            throw new IllegalStateException("Broken callback");
        });
        Validator<Object> shared = Validator.builder(Object.class).rule(value -> {
            throw new IllegalStateException("Broken inclusion");
        }).build();
        Consumer<Validator.Builder<Person>> inclusion = rules -> rules.include(shared);
        return Stream.of(
                Arguments.of("predicate", predicate, "", "Broken predicate"),
                Arguments.of("extractor", extractor, ".address", "Broken extractor"),
                Arguments.of("guard", guard, "", "Broken guard"),
                Arguments.of("custom callback", custom, "", "Broken callback"),
                Arguments.of("included supertype validator", inclusion, "", "Broken inclusion")
        );
    }

    private static List<?> anyOfOptionFailures(ValidationError error) {
        assertEquals(Collections.singleton("optionFailures"), error.getAttributes().keySet());
        Object failures = error.getAttributes().get("optionFailures");
        assertTrue(failures instanceof List<?>, "optionFailures must be a list in option-definition order");
        return (List<?>) failures;
    }

    private static Map<?, ?> anyOfOptionFailure(ValidationError error, int entryIndex) {
        Object entry = anyOfOptionFailures(error).get(entryIndex);
        assertTrue(entry instanceof Map<?, ?>, "Each failed-option entry must contain optionIndex and errors");
        Map<?, ?> fields = (Map<?, ?>) entry;
        assertEquals(2, fields.size());
        assertTrue(fields.containsKey("optionIndex"));
        assertTrue(fields.containsKey("errors"));
        return fields;
    }

    private static void assertAnyOfOptionIndexes(ValidationError error, int... indexes) {
        assertEquals(indexes.length, anyOfOptionFailures(error).size());
        for (int entry = 0; entry < indexes.length; entry++) {
            assertEquals(indexes[entry], anyOfOptionFailure(error, entry).get("optionIndex"));
        }
    }

    private static List<ValidationError> anyOfOptionErrors(ValidationError error, int entryIndex) {
        Object errors = anyOfOptionFailure(error, entryIndex).get("errors");
        assertTrue(errors instanceof List<?>, "Each failed option must contain a list of ValidationError objects");
        List<?> entries = (List<?>) errors;
        assertFalse(entries.isEmpty(), "A failed option must have at least one diagnostic error");
        List<ValidationError> typed = new ArrayList<>();
        for (Object entry : entries) {
            assertTrue(entry instanceof ValidationError, "Reuse ValidationError for option diagnostics");
            typed.add((ValidationError) entry);
        }
        return typed;
    }

    private static void assertAnyOfDiagnosticsImmutable(ValidationError error) {
        assertImmutableAttributes(error);
        List<?> failures = anyOfOptionFailures(error);
        assertUnmodifiableDiagnosticList(failures);
        for (int index = 0; index < failures.size(); index++) {
            Map<?, ?> entry = anyOfOptionFailure(error, index);
            assertThrows(UnsupportedOperationException.class, () -> entry.put(null, null));
            List<?> diagnosticErrors = (List<?>) entry.get("errors");
            assertUnmodifiableDiagnosticList(diagnosticErrors);
            for (ValidationError diagnostic : anyOfOptionErrors(error, index)) {
                // Custom attribute values are deliberately not traversed or frozen.
                assertImmutableAttributes(diagnostic);
            }
        }
    }

    private static void assertUnmodifiableDiagnosticList(List<?> list) {
        assertThrows(UnsupportedOperationException.class, () -> list.add(null));
        if (!list.isEmpty()) {
            assertThrows(UnsupportedOperationException.class, () -> list.set(0, null));
            assertThrows(UnsupportedOperationException.class, () -> list.remove(0));
        }
    }

    private static Stream<Arguments> derivedSinkTargets() {
        Function<Validator.ErrorSink, Validator.ErrorSink> field = errors -> errors.field("child");
        Function<Validator.ErrorSink, Validator.ErrorSink> index = errors -> errors.atIndex(2);
        Function<Validator.ErrorSink, Validator.ErrorSink> nested = errors -> errors.field("lines")
                .atIndex(2)
                .field("sku");
        return Stream.of(
                Arguments.of("field", field, ".child"),
                Arguments.of("index", index, "[2]"),
                Arguments.of("nested field/index", nested, ".lines[2].sku")
        );
    }

    private static Stream<Arguments> composedSinkPathCases() {
        List<Arguments> cases = new ArrayList<>();
        Function<Validator.ErrorSink, Validator.ErrorSink> fieldIndexField = errors -> errors.field("lines")
                .atIndex(2)
                .field("sku");
        Function<Validator.ErrorSink, Validator.ErrorSink> indexFieldIndex = errors -> errors.atIndex(1)
                .field("codes")
                .atIndex(0);
        Function<Validator.ErrorSink, Validator.ErrorSink> fields = errors -> errors.field("address").field("street");
        Function<Validator.ErrorSink, Validator.ErrorSink> indexes = errors -> errors.atIndex(1).atIndex(0);
        for (boolean fieldScope : new boolean[] { false, true }) {
            String scope = fieldScope ? "extracted node" : "root";
            cases.add(Arguments.of("field/index/field at " + scope, fieldIndexField, ".lines[2].sku", fieldScope));
            cases.add(Arguments.of("index/field/index at " + scope, indexFieldIndex, "[1].codes[0]", fieldScope));
            cases.add(Arguments.of("fields at " + scope, fields, ".address.street", fieldScope));
            cases.add(Arguments.of("indexes at " + scope, indexes, "[1][0]", fieldScope));
        }
        return cases.stream();
    }

    private static Stream<Arguments> derivedSinkReportingCases() {
        List<Arguments> cases = new ArrayList<>();
        Function<Validator.ErrorSink, Validator.ErrorSink> field = errors -> errors.field("child");
        Function<Validator.ErrorSink, Validator.ErrorSink> index = errors -> errors.atIndex(2);
        List<Function<Validator.ErrorSink, Validator.ErrorSink>> targets = Arrays.asList(field, index);
        String[] suffixes = { ".child", "[2]" };
        Consumer<Validator.ErrorSink> generic = errors -> errors.add();
        Consumer<Validator.ErrorSink> coded = errors -> errors.add("code.only");
        Consumer<Validator.ErrorSink> messaged = errors -> errors.add("code.message", "Explicit message");
        Map<String, Object> attributes = Collections.singletonMap("min", 18);
        Consumer<Validator.ErrorSink> rich = errors -> errors.add("code.rich", "Rich message", attributes);
        String defaultMessage = defaultCustomMessage();
        for (int i = 0; i < targets.size(); i++) {
            Function<Validator.ErrorSink, Validator.ErrorSink> select = targets.get(i);
            String suffix = suffixes[i];
            cases.add(
                    Arguments.of(
                            suffix + " add()",
                            select,
                            suffix,
                            generic,
                            "rule.unsatisfied",
                            defaultMessage,
                            Collections.emptyMap()
                    )
            );
            cases.add(
                    Arguments.of(
                            suffix + " add(code)",
                            select,
                            suffix,
                            coded,
                            "code.only",
                            defaultMessage,
                            Collections.emptyMap()
                    )
            );
            cases.add(
                    Arguments.of(
                            suffix + " add(code, message)",
                            select,
                            suffix,
                            messaged,
                            "code.message",
                            "Explicit message",
                            Collections.emptyMap()
                    )
            );
            cases.add(
                    Arguments.of(
                            suffix + " add(code, message, attributes)",
                            select,
                            suffix,
                            rich,
                            "code.rich",
                            "Rich message",
                            attributes
                    )
            );
        }
        return cases.stream();
    }

    private static void assertExpiredSinkOperations(Validator.ErrorSink sink) {
        assertNotNull(sink);
        assertAll(
                () -> assertThrows(IllegalStateException.class, sink::add),
                () -> assertThrows(IllegalStateException.class, () -> sink.add("late")),
                () -> assertThrows(IllegalStateException.class, () -> sink.add("late", "Late report")),
                () -> assertThrows(
                        IllegalStateException.class,
                        () -> sink.add("late", "Late report", Collections.singletonMap("min", 18))
                ),
                () -> assertThrows(IllegalStateException.class, () -> sink.add((String) null)),
                () -> assertThrows(IllegalStateException.class, () -> sink.add("late", null)),
                () -> assertThrows(IllegalStateException.class, () -> sink.add("late", "Late report", null)),
                () -> assertThrows(IllegalStateException.class, () -> sink.field("late")),
                () -> assertThrows(IllegalStateException.class, () -> sink.atIndex(0)),
                () -> assertThrows(IllegalStateException.class, () -> sink.field(null)),
                () -> assertThrows(IllegalStateException.class, () -> sink.atIndex(-1))
        );
    }

    private static Stream<Arguments> metadataAddOverloads() {
        Consumer<Validator.ErrorSink> coded = errors -> errors.add("code.only");
        Consumer<Validator.ErrorSink> messaged = errors -> errors.add("code.message", "Explicit message");
        Map<String, Object> attributes = Collections.singletonMap("min", 18);
        Consumer<Validator.ErrorSink> rich = errors -> errors.add("code.attributes", "Rich message", attributes);

        return Stream.of(
                Arguments.of("add(code)", coded, "code.only", defaultCustomMessage(), Collections.emptyMap()),
                Arguments
                        .of("add(code, message)", messaged, "code.message", "Explicit message", Collections.emptyMap()),
                Arguments.of("add(code, message, attributes)", rich, "code.attributes", "Rich message", attributes)
        );
    }

    private static Stream<Arguments> invalidAddMetadata() {
        List<Arguments> cases = new ArrayList<>();
        String[] invalidCodes = { null, "", " ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" };
        for (int codeIndex = 0; codeIndex < invalidCodes.length; codeIndex++) {
            String code = invalidCodes[codeIndex];
            List<Consumer<Validator.ErrorSink>> reports = Arrays.asList(
                    errors -> errors.add(code),
                    errors -> errors.add(code, "Explicit message"),
                    errors -> errors.add(code, "Rich message", Collections.singletonMap("min", 18))
            );
            for (int overload = 0; overload < reports.size(); overload++) {
                cases.add(
                        Arguments
                                .of("overload " + (overload + 1) + ", invalid code " + codeIndex, reports.get(overload))
                );
            }
        }
        Consumer<Validator.ErrorSink> nullMessage = errors -> errors.add("custom.code", null);
        Consumer<Validator.ErrorSink> richNullMessage = errors -> errors
                .add("custom.code", null, Collections.singletonMap("min", 18));
        Consumer<Validator.ErrorSink> nullAttributes = errors -> errors.add("custom.code", "Custom message", null);
        cases.add(Arguments.of("add(code, null)", nullMessage));
        cases.add(Arguments.of("add(code, null, attributes)", richNullMessage));
        cases.add(Arguments.of("add(code, message, null)", nullAttributes));
        return cases.stream();
    }

    private static Stream<Arguments> nullAddMetadata() {
        Consumer<Validator.ErrorSink> nullCode = errors -> errors.add(null);
        Consumer<Validator.ErrorSink> messagedNullCode = errors -> errors.add(null, "Custom message");
        Consumer<Validator.ErrorSink> richNullCode = errors -> errors
                .add(null, "Custom message", Collections.singletonMap("min", 18));
        Consumer<Validator.ErrorSink> nullMessage = errors -> errors.add("custom.code", null);
        Consumer<Validator.ErrorSink> richNullMessage = errors -> errors
                .add("custom.code", null, Collections.singletonMap("min", 18));
        Consumer<Validator.ErrorSink> nullAttributes = errors -> errors.add("custom.code", "Custom message", null);
        return Stream.of(
                Arguments.of("add(null)", nullCode),
                Arguments.of("add(null, message)", messagedNullCode),
                Arguments.of("add(null, message, attributes)", richNullCode),
                Arguments.of("add(code, null)", nullMessage),
                Arguments.of("add(code, null, attributes)", richNullMessage),
                Arguments.of("add(code, message, null)", nullAttributes)
        );
    }

    private static Stream<Arguments> expiredAddOverloadsWithInvalidMetadata() {
        Consumer<Validator.ErrorSink> coded = errors -> errors.add(null);
        Consumer<Validator.ErrorSink> messaged = errors -> errors.add("custom.code", null);
        Consumer<Validator.ErrorSink> rich = errors -> errors.add("custom.code", "Custom message", null);
        return Stream.of(
                Arguments.of("add(null)", coded),
                Arguments.of("add(code, null)", messaged),
                Arguments.of("add(code, message, null)", rich)
        );
    }

    private static Stream<Arguments> addOverloadsWithNonblankCodes() {
        List<Arguments> cases = new ArrayList<>();
        String[] codes = { " custom.code ", "\u2003custom.code\u3000", "custom code", "#.elsewhere[2]" };
        Map<String, Object> attributes = Collections.singletonMap("min", 18);
        String defaultMessage = defaultCustomMessage();
        for (String code : codes) {
            Consumer<Validator.ErrorSink> coded = errors -> errors.add(code);
            Consumer<Validator.ErrorSink> messaged = errors -> errors.add(code, "Explicit message");
            Consumer<Validator.ErrorSink> rich = errors -> errors.add(code, "Rich message", attributes);
            cases.add(Arguments.of("add(code): " + code, coded, code, defaultMessage, Collections.emptyMap()));
            cases.add(
                    Arguments.of(
                            "add(code, message): " + code,
                            messaged,
                            code,
                            "Explicit message",
                            Collections.emptyMap()
                    )
            );
            cases.add(Arguments.of("add(code, message, attributes): " + code, rich, code, "Rich message", attributes));
        }
        return cases.stream();
    }

    private static Stream<Arguments> addOverloadsWithBlankMessages() {
        List<Arguments> cases = new ArrayList<>();
        String[] messages = { "", "   ", "\t\r\n", "\u2003", "\u3000", " \t\u2003\u3000\r\n" };
        Map<String, Object> attributes = Collections.singletonMap("min", 18);
        for (int messageIndex = 0; messageIndex < messages.length; messageIndex++) {
            String message = messages[messageIndex];
            Consumer<Validator.ErrorSink> messaged = errors -> errors.add("message.override", message);
            Consumer<Validator.ErrorSink> rich = errors -> errors.add("message.override", message, attributes);
            cases.add(
                    Arguments.of("add(code, message), blank " + messageIndex, messaged, message, Collections.emptyMap())
            );
            cases.add(Arguments.of("add(code, message, attributes), blank " + messageIndex, rich, message, attributes));
        }
        return cases.stream();
    }

    private static String defaultCustomMessage() {
        ValidationError error = Validator.builder(String.class)
                .custom((value, errors) -> errors.add())
                .build()
                .validate(null)
                .get(0);
        assertNonblankMessage(error);
        return error.getMessage();
    }

    private static void assertAddedMetadata(
            ValidationError error,
            String path,
            String code,
            String message,
            Map<String, ?> attributes
    ) {
        assertAll(
                () -> assertEquals(path, error.getPath()),
                () -> assertEquals(code, error.getCode()),
                () -> assertEquals(message, error.getMessage()),
                () -> assertEquals(attributes, error.getAttributes())
        );
        assertImmutableAttributes(error);
    }

    private static void assertDefaultCustomError(ValidationError error, String path) {
        assertEquals(path, error.getPath());
        assertEquals("rule.unsatisfied", error.getCode());
        assertNonblankMessage(error);
        assertEmptyImmutableAttributes(error);
    }

    private static void assertDistinctCustomSinks(List<Validator.ErrorSink> sinks) {
        Set<Validator.ErrorSink> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Validator.ErrorSink sink : sinks) {
            assertNotNull(sink);
            assertTrue(distinct.add(sink), "Each custom callback invocation must receive a fresh sink");
        }
    }

    private static Stream<Arguments> attributeFreeRuleConfigurations() {
        Consumer<Validator.Builder<String>> defaultRule = rules -> rules.rule(value -> false);
        Consumer<Validator.Builder<String>> codedRule = rules -> rules.rule("text.invalid", value -> false);
        Consumer<Validator.Builder<String>> messagedRule = rules -> rules
                .rule("text.invalid", "Text is invalid", value -> false);
        Consumer<Validator.Builder<String>> defaultNotNull = rules -> rules.notNull();
        Consumer<Validator.Builder<String>> codedNotNull = rules -> rules.notNull("text.required");
        Consumer<Validator.Builder<String>> messagedNotNull = rules -> rules
                .notNull("text.required", "Text is required");

        return Stream.of(
                Arguments.of("rule(predicate)", defaultRule, "rule.unsatisfied"),
                Arguments.of("rule(code, predicate)", codedRule, "text.invalid"),
                Arguments.of("rule(code, message, predicate)", messagedRule, "text.invalid"),
                Arguments.of("notNull()", defaultNotNull, "notNull"),
                Arguments.of("notNull(code)", codedNotNull, "text.required"),
                Arguments.of("notNull(code, message)", messagedNotNull, "text.required")
        );
    }

    private static void assertEmptyImmutableAttributes(ValidationError error) {
        assertImmutableAttributes(error);
        Map<String, Object> attributes = error.getAttributes();

        assertEquals(Collections.emptyMap(), attributes);
        assertAll(
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.computeIfAbsent("test.attribute", key -> "unexpected")
                ),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.merge("test.attribute", "unexpected", (oldValue, newValue) -> newValue)
                )
        );
        assertEquals(Collections.emptyMap(), error.getAttributes());
    }

    private static void assertImmutableAttributes(ValidationError error) {
        Map<String, Object> attributes = error.getAttributes();
        assertNotNull(attributes);
        Map<String, Object> snapshot = new HashMap<>(attributes);
        Object unexpectedValue = new Object();

        assertAll(
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.put("test.attribute", unexpectedValue)
                ),
                () -> assertThrows(
                        UnsupportedOperationException.class,
                        () -> attributes.putAll(Collections.singletonMap("test.attribute", unexpectedValue))
                )
        );
        assertEquals(snapshot, attributes);
        assertEquals(snapshot, error.getAttributes());
    }

    private static <T> void assertConcurrentResults(
            Validator<T> validator,
            List<T> inputs,
            String[][] expectedErrors
    ) throws Exception {
        assertConcurrentResults(validator, inputs, expectedErrors, (input, errors) -> {
        });
    }

    private static <T> void assertConcurrentResults(
            Validator<T> validator,
            List<T> inputs,
            String[][] expectedErrors,
            BiConsumer<T, List<ValidationError>> additionalAssertions
    ) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(inputs.size());

        try {
            List<Future<List<List<ValidationError>>>> results = new ArrayList<>();
            for (T input : inputs) {
                results.add(executor.submit(() -> {
                    List<List<ValidationError>> snapshots = new ArrayList<>();
                    for (int iteration = 0; iteration < CONCURRENT_VALIDATIONS_PER_INPUT; iteration++) {
                        snapshots.add(validator.validate(input));
                    }
                    return snapshots;
                }));
            }

            ValidationError extraError = new ValidationError("#", "unexpected", "Unexpected error");
            for (int inputIndex = 0; inputIndex < inputs.size(); inputIndex++) {
                List<List<ValidationError>> snapshots = results.get(inputIndex).get(15, TimeUnit.SECONDS);
                assertEquals(CONCURRENT_VALIDATIONS_PER_INPUT, snapshots.size());
                for (List<ValidationError> errors : snapshots) {
                    assertErrorsAt(errors, expectedErrors[inputIndex]);
                    assertThrows(UnsupportedOperationException.class, () -> errors.add(extraError));
                    errors.forEach(ValidatorTest::assertImmutableAttributes);
                    additionalAssertions.accept(inputs.get(inputIndex), errors);
                }
            }
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS), "Validation workers did not stop");
        }
    }

    private static List<ValidationError> validateAtRootOrNameField(
            Validator<String> validator,
            boolean fieldScope,
            String value
    ) {
        if (!fieldScope) {
            return validator.validate(value);
        }
        Validator<Person> parent = Validator.builder(Person.class)
                .field("name", Person::getName, name -> name.include(validator))
                .build();
        return parent.validate(new Person(value, null, 18, Collections.emptyList()));
    }

    private static void awaitConcurrentValidation(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Concurrent validation was interrupted", e);
        } catch (BrokenBarrierException | TimeoutException e) {
            throw new AssertionError("Concurrent validations did not reach the barrier", e);
        }
    }

    private static ValidationError assertSingleErrorAt(List<ValidationError> errors, String path, String code) {
        assertEquals(1, errors.size());
        ValidationError error = errors.get(0);
        assertAll(
                () -> assertEquals(path, error.getPath()),
                () -> assertEquals(code, error.getCode())
        );
        return error;
    }

    private static void assertErrorsAt(List<ValidationError> errors, String... expected) {
        List<String> actual = new ArrayList<>();
        for (ValidationError error : errors) {
            actual.add(error.getPath() + " [" + error.getCode() + "]");
        }
        List<String> expectedErrors = new ArrayList<>(Arrays.asList(expected));
        Collections.sort(actual);
        Collections.sort(expectedErrors);
        assertEquals(expectedErrors, actual);
    }

    private static void assertSingleError(List<ValidationError> errors, String code, String message) {
        assertSingleErrorWithCode(errors, code);
        assertEquals(message, errors.get(0).getMessage());
    }

    private static void assertSingleErrorWithCode(List<ValidationError> errors, String code) {
        assertEquals(1, errors.size());
        ValidationError error = errors.get(0);
        assertAll(
                () -> assertEquals("#", error.getPath()),
                () -> assertEquals(code, error.getCode())
        );
    }

    private static void assertNonblankMessage(ValidationError error) {
        assertNotNull(error.getMessage());
        assertFalse(error.getMessage().trim().isEmpty());
    }

    private static void assertExceptionDetails(
            ValidationError error,
            Class<? extends Throwable> exceptionType,
            String exceptionMessage
    ) {
        assertTrue(
                error.getMessage().startsWith(exceptionType.getName()),
                "Execution failure must start with the binary exception class name: " + exceptionType.getName()
        );
        if (exceptionMessage != null) {
            assertTrue(error.getMessage().contains(exceptionMessage));
        }
    }

    private static final class ThrowingMessageException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        @Override
        public String getMessage() {
            throw new IllegalStateException("Exception message is unavailable");
        }
    }

    // Remaining 49 phases: character, numeric, decimal, exclusion, size and time.

    private enum PendingNumericRule {
        MAX("max"),
        BETWEEN("between"),
        POSITIVE("positive"),
        POSITIVE_OR_ZERO("positiveOrZero"),
        NEGATIVE("negative"),
        NEGATIVE_OR_ZERO("negativeOrZero");

        private final String code;

        PendingNumericRule(String code) {
            this.code = code;
        }
    }

    private static final class PendingNumericCase<N extends Number> {
        private final String name;

        private final N lower;

        private final N upper;

        private final List<N> ordered;

        private final List<N> signs;

        private final Supplier<Validator.NumericRules<N, ?>> factory;

        private final Function<String, N> parse;

        private PendingNumericCase(
                String name,
                Function<String, N> parse,
                Supplier<Validator.NumericRules<N, ?>> factory,
                String lower,
                String upper,
                String... ordered
        ) {
            this.name = name;
            this.parse = parse;
            this.lower = parse.apply(lower);
            this.upper = parse.apply(upper);
            this.ordered = Arrays.stream(ordered).map(parse).collect(java.util.stream.Collectors.toList());
            this.signs = Arrays.asList(null, parse.apply("-1"), parse.apply("0"), parse.apply("1"));
            this.factory = factory;
        }

        private void verify(PendingNumericRule rule, int overload, boolean field) {
            Validator.NumericRules<N, ?> node = factory.get();
            assertSame(
                    node,
                    registerPendingNumeric(node, rule, overload, lower, upper, " #.number.custom[1] ", "\t \n")
            );
            Validator<N> template = node.build();
            String code = overload == 0 ? rule.code : " #.number.custom[1] ";
            List<N> inputs = new ArrayList<>();
            List<Boolean> passes = new ArrayList<>();
            if (rule == PendingNumericRule.MAX || rule == PendingNumericRule.BETWEEN) {
                inputs.add(null);
                passes.add(false);
                for (int i = 0; i < ordered.size(); i++) {
                    inputs.add(ordered.get(i));
                    passes.add(rule == PendingNumericRule.MAX ? i < 4 : i >= 1 && i <= 3);
                }
            } else {
                inputs.addAll(signs);
                switch (rule) {
                    case POSITIVE:
                        passes.addAll(Arrays.asList(false, false, false, true));
                        break;
                    case POSITIVE_OR_ZERO:
                        passes.addAll(Arrays.asList(false, false, true, true));
                        break;
                    case NEGATIVE:
                        passes.addAll(Arrays.asList(false, true, false, false));
                        break;
                    case NEGATIVE_OR_ZERO:
                        passes.addAll(Arrays.asList(false, true, true, false));
                        break;
                    default:
                        throw new AssertionError(rule);
                }
            }
            Map<String, Object> attributes = numericAttributes(rule, lower, upper);
            for (int i = 0; i < inputs.size(); i++) {
                List<ValidationError> errors = pendingErrorsAt(template, field, inputs.get(i));
                if (passes.get(i)) {
                    assertTrue(errors.isEmpty());
                } else {
                    ValidationError error = assertSingleErrorAt(errors, field ? "#.value" : "#", code);
                    assertEquals(attributes, error.getAttributes());
                    assertImmutableAttributes(error);
                    if (overload == 2)
                        assertEquals("\t \n", error.getMessage());
                    else {
                        assertNonblankMessage(error);
                        Validator.NumericRules<N, ?> defaults = factory.get();
                        registerPendingNumeric(defaults, rule, 0, lower, upper, "unused", "Unused");
                        assertEquals(defaults.build().validate(null).get(0).getMessage(), error.getMessage());
                    }
                }
            }
            assertNoConfigurationState(template);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static <N extends Number> Object registerPendingNumeric(
            Validator.NumericRules<N, ?> node,
            PendingNumericRule rule,
            int overload,
            N minimum,
            N maximum,
            String code,
            String message
    ) {
        switch (rule) {
            case MAX:
                return overload == 0 ? node.max(maximum)
                        : overload == 1 ? node.max(maximum, code) : node.max(maximum, code, message);
            case BETWEEN:
                return overload == 0 ? node.between(minimum, maximum)
                        : overload == 1 ? node.between(minimum, maximum, code)
                                : node.between(minimum, maximum, code, message);
            case POSITIVE:
                return overload == 0 ? node.positive()
                        : overload == 1 ? node.positive(code) : node.positive(code, message);
            case POSITIVE_OR_ZERO:
                return overload == 0 ? node.positiveOrZero()
                        : overload == 1 ? node.positiveOrZero(code) : node.positiveOrZero(code, message);
            case NEGATIVE:
                return overload == 0 ? node.negative()
                        : overload == 1 ? node.negative(code) : node.negative(code, message);
            case NEGATIVE_OR_ZERO:
                return overload == 0 ? node.negativeOrZero()
                        : overload == 1 ? node.negativeOrZero(code) : node.negativeOrZero(code, message);
            default:
                throw new AssertionError(rule);
        }
    }

    private static Map<String, Object> numericAttributes(PendingNumericRule rule, Number minimum, Number maximum) {
        Map<String, Object> attributes = new HashMap<>();
        if (rule == PendingNumericRule.BETWEEN)
            attributes.put("min", minimum);
        if (rule == PendingNumericRule.MAX || rule == PendingNumericRule.BETWEEN)
            attributes.put("max", maximum);
        return attributes;
    }

    @ParameterizedTest(name = "{0}, {1}, overload={2}, field={3}")
    @MethodSource("pendingNumericRules")
    void givenEveryNumericRepresentationWhenApplyingTheRemainingConstraintsThenPreservesOrderingPrecisionNullsAndMetadata(
            PendingNumericCase<?> example,
            PendingNumericRule rule,
            int overload,
            boolean field
    ) {
        example.verify(rule, overload, field);
    }

    private static Stream<Arguments> pendingNumericRules() {
        return pendingNumericCases().flatMap(
                example -> Stream.of(PendingNumericRule.values())
                        .flatMap(
                                rule -> Stream.of(0, 1, 2)
                                        .flatMap(
                                                overload -> Stream.of(false, true)
                                                        .map(field -> Arguments.of(example, rule, overload, field))
                                        )
                        )
        );
    }

    private static Stream<PendingNumericCase<?>> pendingNumericCases() {
        List<PendingNumericCase<?>> cases = new ArrayList<>();
        cases.add(new PendingNumericCase<Integer>("Integer", Integer::valueOf, () -> {
            AtomicReference<Validator.NumericRules<Integer, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).intField("n", RemainingFields::v2, node::set);
            return node.get();
        }, "18", "20", "17", "18", "19", "20", "21"));
        cases.add(new PendingNumericCase<Byte>("Byte", Byte::valueOf, () -> {
            AtomicReference<Validator.NumericRules<Byte, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).byteField("n", RemainingFields::v3, node::set);
            return node.get();
        }, "18", "20", "17", "18", "19", "20", "21"));
        cases.add(new PendingNumericCase<Short>("Short", Short::valueOf, () -> {
            AtomicReference<Validator.NumericRules<Short, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).shortField("n", RemainingFields::v4, node::set);
            return node.get();
        }, "18", "20", "17", "18", "19", "20", "21"));
        cases.add(new PendingNumericCase<Long>("Long", Long::valueOf, () -> {
            AtomicReference<Validator.NumericRules<Long, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).longField("n", RemainingFields::v5, node::set);
            return node.get();
        }, "9007199254740993", "9007199254740995", "9007199254740992", "9007199254740993", "9007199254740994",
                "9007199254740995", "9007199254740996"
        ));
        cases.add(new PendingNumericCase<BigInteger>("BigInteger", BigInteger::new, () -> {
            AtomicReference<Validator.NumericRules<BigInteger, ?>> node = new AtomicReference<>();
            Validator.builder(RemainingFields.class).bigIntegerField("n", RemainingFields::v6, node::set);
            return node.get();
        }, "100000000000000000001", "100000000000000000003", "100000000000000000000", "100000000000000000001",
                "100000000000000000002", "100000000000000000003", "100000000000000000004"
        ));
        cases.add(
                new PendingNumericCase<Float>(
                        "Float", Float::valueOf, ValidatorTest::pendingFloatBuilder,
                        "18", "20", "17", "18", "19", "20", "21"
                )
        );
        cases.add(
                new PendingNumericCase<Double>(
                        "Double", Double::valueOf, ValidatorTest::pendingDoubleBuilder,
                        "18", "20", "17", "18", "19", "20", "21"
                )
        );
        cases.add(
                new PendingNumericCase<BigDecimal>(
                        "BigDecimal", BigDecimal::new, ValidatorTest::pendingDecimalBuilder,
                        "18.00", "20.00", "17.99999999999999999999999999999", "18.0", "19", "20.0",
                        "20.00000000000000000000000000001"
                )
        );
        return cases.stream();
    }

    private static Validator.FloatingPointValidatorBuilder<Float> pendingFloatBuilder() {
        AtomicReference<Validator.FloatingPointValidatorBuilder<Float>> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).floatField("n", RemainingFields::v7, node::set);
        return node.get();
    }

    private static Validator.FloatingPointValidatorBuilder<Double> pendingDoubleBuilder() {
        AtomicReference<Validator.FloatingPointValidatorBuilder<Double>> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).doubleField("n", RemainingFields::v8, node::set);
        return node.get();
    }

    private static Validator.DecimalValidatorBuilder pendingDecimalBuilder() {
        AtomicReference<Validator.DecimalValidatorBuilder> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).decimalField("n", RemainingFields::v9, node::set);
        return node.get();
    }

    private static Validator.CharacterValidatorBuilder pendingCharacterBuilder() {
        AtomicReference<Validator.CharacterValidatorBuilder> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).charField("c", RemainingFields::v1, node::set);
        return node.get();
    }

    private static Validator.EnumValidatorBuilder<RemainingState> pendingEnumBuilder() {
        AtomicReference<Validator.EnumValidatorBuilder<RemainingState>> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).enumField("e", RemainingFields::v10, node::set);
        return node.get();
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("pendingNumericBoundConfiguration")
    void givenNullOrInvertedNumericBoundsWhenConfiguringThenRejectsTheArgumentsWithoutRegisteringAPartialConstraint(
            PendingNumericCase<?> example,
            int overload
    ) {
        verifyPendingNumericBounds(example, overload);
    }

    private static <N extends Number> void verifyPendingNumericBounds(PendingNumericCase<N> example, int overload) {
        Validator.NumericRules<N, ?> node = example.factory.get();
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.MAX,
                        overload,
                        example.lower,
                        null,
                        "code",
                        "Message"
                )
        );
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.BETWEEN,
                        overload,
                        null,
                        example.upper,
                        "code",
                        "Message"
                )
        );
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.BETWEEN,
                        overload,
                        example.lower,
                        null,
                        "code",
                        "Message"
                )
        );
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.BETWEEN,
                        overload,
                        example.upper,
                        example.lower,
                        "code",
                        "Message"
                )
        );
        assertTrue(node.build().validate(null).isEmpty());
        registerPendingNumeric(
                node,
                PendingNumericRule.BETWEEN,
                overload,
                example.lower,
                example.lower,
                "code",
                "Message"
        );
        assertTrue(node.build().validate(example.lower).isEmpty());
    }

    private static Stream<Arguments> pendingNumericBoundConfiguration() {
        return pendingNumericCases()
                .flatMap(example -> Stream.of(0, 1, 2).map(overload -> Arguments.of(example, overload)));
    }

    @ParameterizedTest(name = "float={0}, overload={1}")
    @MethodSource("finiteOverloads")
    void givenFloatingPointZerosInfinitiesAndNaNWhenApplyingOrderedRulesThenUsesNumericZeroEqualityAndRejectsNaNBounds(
            boolean singlePrecision,
            int overload
    ) {
        if (singlePrecision)
            verifyPendingFloating(
                    pendingFloatBuilder(),
                    Float.NaN,
                    Float.NEGATIVE_INFINITY,
                    Float.POSITIVE_INFINITY,
                    -0f,
                    0f,
                    overload
            );
        else
            verifyPendingFloating(
                    pendingDoubleBuilder(),
                    Double.NaN,
                    Double.NEGATIVE_INFINITY,
                    Double.POSITIVE_INFINITY,
                    -0d,
                    0d,
                    overload
            );
    }

    private static <N extends Number> void verifyPendingFloating(
            Validator.NumericRules<N, ?> unused,
            N nan,
            N negativeInfinity,
            N positiveInfinity,
            N negativeZero,
            N positiveZero,
            int overload
    ) {
        // Each retained guarded scope is independent, and every rejected call leaves it
        // empty.
        AtomicReference<Validator.NumericRules<N, ?>> captured = new AtomicReference<>();
        unused.onlyIf(value -> true, captured::set);
        Validator.NumericRules<N, ?> node = captured.get();
        if (overload == 0)
            assertThrows(RuntimeException.class, () -> node.min(nan));
        else if (overload == 1)
            assertThrows(RuntimeException.class, () -> node.min(nan, "code"));
        else
            assertThrows(RuntimeException.class, () -> node.min(nan, "code", "Message"));
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.MAX,
                        overload,
                        negativeZero,
                        nan,
                        "code",
                        "Message"
                )
        );
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.BETWEEN,
                        overload,
                        nan,
                        positiveInfinity,
                        "code",
                        "Message"
                )
        );
        assertThrows(
                RuntimeException.class,
                () -> registerPendingNumeric(
                        node,
                        PendingNumericRule.BETWEEN,
                        overload,
                        negativeInfinity,
                        nan,
                        "code",
                        "Message"
                )
        );
        assertTrue(node.build().validate(null).isEmpty());
        registerPendingNumeric(
                node,
                PendingNumericRule.BETWEEN,
                overload,
                negativeInfinity,
                positiveInfinity,
                "range",
                "Range"
        );
        Validator<N> range = node.build();
        assertTrue(range.validate(negativeInfinity).isEmpty());
        assertTrue(range.validate(positiveInfinity).isEmpty());
        assertTrue(range.validate(negativeZero).isEmpty());
        assertTrue(range.validate(positiveZero).isEmpty());
        assertSingleErrorAt(range.validate(nan), "#", overload == 0 ? "between" : "range");
        AtomicReference<Validator.NumericRules<N, ?>> zero = new AtomicReference<>();
        unused.onlyIf(value -> true, zero::set);
        zero.get()
                .min(positiveZero)
                .max(negativeZero)
                .between(positiveZero, negativeZero)
                .positiveOrZero()
                .negativeOrZero();
        assertTrue(zero.get().build().validate(positiveZero).isEmpty());
        assertTrue(zero.get().build().validate(negativeZero).isEmpty());
        for (PendingNumericRule rule : PendingNumericRule.values()) {
            AtomicReference<Validator.NumericRules<N, ?>> fresh = new AtomicReference<>();
            unused.onlyIf(value -> true, fresh::set);
            registerPendingNumeric(fresh.get(), rule, overload, negativeZero, positiveZero, "ordered", "Ordered");
            assertSingleErrorAt(fresh.get().build().validate(nan), "#", overload == 0 ? rule.code : "ordered");
            Validator<N> ordered = fresh.get().build();
            boolean zeroPasses = rule != PendingNumericRule.POSITIVE && rule != PendingNumericRule.NEGATIVE;
            for (N zeroValue : Arrays.asList(negativeZero, positiveZero)) {
                if (zeroPasses)
                    assertTrue(ordered.validate(zeroValue).isEmpty());
                else
                    assertSingleErrorAt(ordered.validate(zeroValue), "#", overload == 0 ? rule.code : "ordered");
            }
            boolean negativeInfinityPasses = rule == PendingNumericRule.MAX || rule == PendingNumericRule.NEGATIVE
                    || rule == PendingNumericRule.NEGATIVE_OR_ZERO;
            boolean positiveInfinityPasses = rule == PendingNumericRule.POSITIVE
                    || rule == PendingNumericRule.POSITIVE_OR_ZERO;
            if (negativeInfinityPasses)
                assertTrue(ordered.validate(negativeInfinity).isEmpty());
            else
                assertSingleErrorAt(ordered.validate(negativeInfinity), "#", overload == 0 ? rule.code : "ordered");
            if (positiveInfinityPasses)
                assertTrue(ordered.validate(positiveInfinity).isEmpty());
            else
                assertSingleErrorAt(ordered.validate(positiveInfinity), "#", overload == 0 ? rule.code : "ordered");
        }
    }

    @ParameterizedTest(name = "value={0}, digit={1}, overload={2}, field={3}")
    @MethodSource("pendingDigitInputs")
    void givenCharacterClassificationWhenApplyingIsDigitThenRecognizesUnicodeDecimalDigitsAndPreservesOwnNullErrors(
            Character input,
            boolean digit,
            int overload,
            boolean field
    ) {
        Validator.CharacterValidatorBuilder node = pendingCharacterBuilder();
        assertSame(node, registerPendingDigit(node, overload, " #.digit[1] ", "\t \n"));
        List<ValidationError> errors = pendingErrorsAt(node.build(), field, input);
        if (digit)
            assertTrue(errors.isEmpty());
        else {
            ValidationError error = assertSingleErrorAt(
                    errors,
                    field ? "#.value" : "#",
                    overload == 0 ? "isDigit" : " #.digit[1] "
            );
            assertEmptyImmutableAttributes(error);
            if (overload == 2)
                assertEquals("\t \n", error.getMessage());
            else
                assertNonblankMessage(error);
        }
        assertNoConfigurationState(node.build());
    }

    private static Object registerPendingDigit(
            Validator.CharacterValidatorBuilder node,
            int overload,
            String code,
            String message
    ) {
        return overload == 0 ? node.isDigit() : overload == 1 ? node.isDigit(code) : node.isDigit(code, message);
    }

    private static Stream<Arguments> pendingDigitInputs() {
        List<Arguments> result = new ArrayList<>();
        Character[] chars = { null, '0', '9', '\u0661', '\uFF10', 'A', '\u03a9', '\u00b2', '\u2163', '?', '\u0000',
                '\uD835' };
        boolean[] passes = { false, true, true, true, true, false, false, false, false, false, false, false };
        for (int i = 0; i < chars.length; i++)
            for (int overload = 0; overload < 3; overload++)
                for (boolean field : new boolean[] { false, true })
                    result.add(Arguments.of(chars[i], passes[i], overload, field));
        return result.stream();
    }

    @ParameterizedTest(name = "input={0}, integer={1}, fraction={2}, overload={4}, field={5}")
    @MethodSource("pendingDecimalDigitInputs")
    void givenBigDecimalRepresentationsWhenApplyingDigitsThenCountsDeclaredScaleWithoutRoundingOrOverflow(
            BigDecimal value,
            int integerPlaces,
            int fractionPlaces,
            boolean passes,
            int overload,
            boolean field
    ) {
        Validator.DecimalValidatorBuilder node = pendingDecimalBuilder();
        assertSame(
                node,
                registerPendingDigits(node, integerPlaces, fractionPlaces, overload, "digits.custom", "\t \n")
        );
        List<ValidationError> errors = pendingErrorsAt(node.build(), field, value);
        if (passes)
            assertTrue(errors.isEmpty());
        else {
            ValidationError error = assertSingleErrorAt(
                    errors,
                    field ? "#.value" : "#",
                    overload == 0 ? "digits" : "digits.custom"
            );
            Map<String, Object> expected = new HashMap<>();
            expected.put("integerPlaces", integerPlaces);
            expected.put("fractionPlaces", fractionPlaces);
            assertEquals(expected, error.getAttributes());
            assertImmutableAttributes(error);
            if (overload == 2)
                assertEquals("\t \n", error.getMessage());
            else
                assertNonblankMessage(error);
        }
        assertNoConfigurationState(node.build());
    }

    private static Object registerPendingDigits(
            Validator.DecimalValidatorBuilder node,
            int integerPlaces,
            int fractionPlaces,
            int overload,
            String code,
            String message
    ) {
        return overload == 0 ? node.digits(integerPlaces, fractionPlaces)
                : overload == 1 ? node.digits(integerPlaces, fractionPlaces, code)
                        : node.digits(integerPlaces, fractionPlaces, code, message);
    }

    private static Stream<Arguments> pendingDecimalDigitInputs() {
        List<Arguments> result = new ArrayList<>();
        Object[][] values = {
                { null, 3, 2, false }, { new BigDecimal("123.45"), 3, 2, true },
                { new BigDecimal("-123.45"), 3, 2, true },
                { new BigDecimal("1234.5"), 3, 2, false }, { new BigDecimal("1.234"), 3, 2, false },
                { new BigDecimal("1.2300"), 3, 2, false }, { new BigDecimal("0.01"), 0, 2, true },
                { new BigDecimal("0"), 0, 0, false }, { new BigDecimal("0"), 1, 0, true },
                { new BigDecimal("0.00"), 0, 2, true },
                { new BigDecimal("1E+3"), 3, 0, false }, { new BigDecimal("1E+3"), 4, 0, true },
                { new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE), Integer.MAX_VALUE, 0, false },
                { new BigDecimal(BigInteger.ONE, Integer.MAX_VALUE), 0, Integer.MAX_VALUE, true }
        };
        for (Object[] value : values)
            for (int overload = 0; overload < 3; overload++)
                for (boolean field : new boolean[] { false, true })
                    result.add(Arguments.of(value[0], value[1], value[2], value[3], overload, field));
        return result.stream();
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenNegativeDecimalDigitLimitsWhenConfiguringThenRejectsEitherLimitAndLeavesEarlierRulesUsable(int overload) {
        Validator.DecimalValidatorBuilder node = pendingDecimalBuilder();
        for (int[] limits : new int[][] { { -1, 0 }, { 0, -1 }, { Integer.MIN_VALUE, 2 } })
            assertThrows(
                    RuntimeException.class,
                    () -> registerPendingDigits(node, limits[0], limits[1], overload, "code", "Message")
            );
        assertTrue(node.build().validate(null).isEmpty());
        node.digits(3, 2).min(new BigDecimal("0"));
        assertTrue(node.build().validate(new BigDecimal("1.23")).isEmpty());
    }

    @ParameterizedTest(name = "overload={0}, field={1}")
    @MethodSource("pendingOverloadsAndPaths")
    void givenForbiddenEnumValuesWhenTheCallerChangesTheCollectionThenRetainsItsSnapshotAndOnlyRejectsExplicitMembership(
            int overload,
            boolean field
    ) {
        List<RemainingState> forbidden = new ArrayList<>(Collections.singletonList(RemainingState.OTHER));
        Validator.EnumValidatorBuilder<RemainingState> node = pendingEnumBuilder();
        assertSame(node, registerPendingNoneOf(node, forbidden, overload, "forbidden.custom", "\t \n"));
        forbidden.clear();
        forbidden.add(RemainingState.READY);
        forbidden.add(null);
        Validator<RemainingState> template = node.build();
        assertTrue(pendingErrorsAt(template, field, RemainingState.READY).isEmpty());
        assertTrue(pendingErrorsAt(template, field, null).isEmpty());
        ValidationError error = assertSingleErrorAt(
                pendingErrorsAt(template, field, RemainingState.OTHER),
                field ? "#.value" : "#",
                overload == 0 ? "noneOf" : "forbidden.custom"
        );
        assertEquals(
                Collections.singletonMap("forbiddenValues", Collections.singleton(RemainingState.OTHER)),
                error.getAttributes()
        );
        assertImmutableAttributes(error);
        Collection<?> snapshot = (Collection<?>) error.getAttributes().get("forbiddenValues");
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add(null));
        if (overload == 2)
            assertEquals("\t \n", error.getMessage());
        else
            assertNonblankMessage(error);
        node.notNull();
        assertSingleErrorAt(node.build().validate(null), "#", "notNull");
        assertTrue(template.validate(null).isEmpty());
        Validator.EnumValidatorBuilder<RemainingState> explicit = pendingEnumBuilder();
        registerPendingNoneOf(
                explicit,
                Arrays.asList(null, RemainingState.OTHER),
                overload,
                "forbidden.custom",
                "Message"
        );
        assertSingleErrorAt(explicit.build().validate(null), "#", overload == 0 ? "noneOf" : "forbidden.custom");
        Validator.EnumValidatorBuilder<RemainingState> empty = pendingEnumBuilder();
        registerPendingNoneOf(empty, Collections.emptySet(), overload, "forbidden.custom", "Message");
        assertTrue(empty.build().validate(null).isEmpty());
        assertTrue(empty.build().validate(RemainingState.OTHER).isEmpty());
        assertNoConfigurationState(template);
    }

    private static Object registerPendingNoneOf(
            Validator.EnumValidatorBuilder<RemainingState> node,
            Collection<? extends RemainingState> values,
            int overload,
            String code,
            String message
    ) {
        return overload == 0 ? node.noneOf(values)
                : overload == 1 ? node.noneOf(values, code) : node.noneOf(values, code, message);
    }

    private static Stream<Arguments> pendingOverloadsAndPaths() {
        return Stream.of(0, 1, 2)
                .flatMap(overload -> Stream.of(false, true).map(field -> Arguments.of(overload, field)));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 1, 2 })
    void givenANullForbiddenCollectionWhenConfiguringThenRejectsTheCollectionAndPreservesAnEmptyBuilder(int overload) {
        Validator.EnumValidatorBuilder<RemainingState> node = pendingEnumBuilder();
        assertThrows(RuntimeException.class, () -> registerPendingNoneOf(node, null, overload, "code", "Message"));
        assertTrue(node.build().validate(null).isEmpty());
    }

    private static <V> List<ValidationError> pendingErrorsAt(Validator<V> template, boolean field, V value) {
        if (!field)
            return template.validate(value);
        return Validator.builder(Object.class)
                .clock(PENDING_CLOCK)
                .field("value", ignored -> value, node -> node.include(template))
                .build()
                .validate(new Object());
    }

    private static final class PendingSizeCase<C> {
        private final String name;

        private final C empty;

        private final C full;

        private final Supplier<Validator.ContainerSizeRules<C, ?>> factory;

        private PendingSizeCase(String name, C empty, C full, Supplier<Validator.ContainerSizeRules<C, ?>> factory) {
            this.name = name;
            this.empty = empty;
            this.full = full;
            this.factory = factory;
        }

        private void verify(boolean minimum, int bound, int overload, boolean field) {
            Validator.ContainerSizeRules<C, ?> node = factory.get();
            assertSame(node, registerPendingSize(node, minimum, bound, overload, "size.custom", "\t \n"));
            Validator<C> template = node.build();
            String code = overload == 0 ? minimum ? "minSize" : "maxSize" : "size.custom";
            List<C> inputs = Arrays.asList(null, empty, full);
            boolean[] passes = { false, minimum ? bound == 0 : true, minimum ? bound <= 2 : bound >= 2 };
            for (int i = 0; i < inputs.size(); i++) {
                List<ValidationError> errors = pendingErrorsAt(template, field, inputs.get(i));
                if (passes[i])
                    assertTrue(errors.isEmpty());
                else {
                    ValidationError error = assertSingleErrorAt(errors, field ? "#.value" : "#", code);
                    assertEquals(
                            Collections.singletonMap(minimum ? "minSize" : "maxSize", bound),
                            error.getAttributes()
                    );
                    assertImmutableAttributes(error);
                    if (overload == 2)
                        assertEquals("\t \n", error.getMessage());
                    else
                        assertNonblankMessage(error);
                }
            }
            assertNoConfigurationState(template);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static <C> PendingSizeCase<C> pendingSizeCase(
            String name,
            C empty,
            C full,
            Consumer<Consumer<Validator.ContainerSizeRules<C, ?>>> selector
    ) {
        return new PendingSizeCase<>(name, empty, full, () -> {
            AtomicReference<Validator.ContainerSizeRules<C, ?>> captured = new AtomicReference<>();
            selector.accept(captured::set);
            return captured.get();
        });
    }

    private static Stream<PendingSizeCase<?>> pendingSizeCases() {
        RemainingFields values = new RemainingFields(false);
        return Stream.of(
                pendingSizeCase(
                        "iterable",
                        Collections.<String>emptyList(),
                        values.v15(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .iterableField("value", RemainingFields::v15, consumer)
                ),
                pendingSizeCase(
                        "array",
                        new String[0],
                        values.v16(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .arrayField("value", RemainingFields::v16, consumer)
                ),
                pendingSizeCase(
                        "map",
                        new LinkedHashMap<UnprintableKey, String>(),
                        values.v17(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .mapField("value", RemainingFields::v17, consumer)
                ),
                pendingSizeCase(
                        "boolean[]",
                        new boolean[0],
                        values.v18(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .booleanArrayField("value", RemainingFields::v18, consumer)
                ),
                pendingSizeCase(
                        "char[]",
                        new char[0],
                        values.v19(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .charArrayField("value", RemainingFields::v19, consumer)
                ),
                pendingSizeCase(
                        "byte[]",
                        new byte[0],
                        values.v20(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .byteArrayField("value", RemainingFields::v20, consumer)
                ),
                pendingSizeCase(
                        "short[]",
                        new short[0],
                        values.v21(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .shortArrayField("value", RemainingFields::v21, consumer)
                ),
                pendingSizeCase(
                        "int[]",
                        new int[0],
                        values.v22(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .intArrayField("value", RemainingFields::v22, consumer)
                ),
                pendingSizeCase(
                        "long[]",
                        new long[0],
                        values.v23(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .longArrayField("value", RemainingFields::v23, consumer)
                ),
                pendingSizeCase(
                        "float[]",
                        new float[0],
                        values.v24(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .floatArrayField("value", RemainingFields::v24, consumer)
                ),
                pendingSizeCase(
                        "double[]",
                        new double[0],
                        values.v25(),
                        consumer -> Validator.builder(RemainingFields.class)
                                .doubleArrayField("value", RemainingFields::v25, consumer)
                )
        );
    }

    private static <C> Object registerPendingSize(
            Validator.ContainerSizeRules<C, ?> node,
            boolean minimum,
            int bound,
            int overload,
            String code,
            String message
    ) {
        if (minimum)
            return overload == 0 ? node.minSize(bound)
                    : overload == 1 ? node.minSize(bound, code) : node.minSize(bound, code, message);
        return overload == 0 ? node.maxSize(bound)
                : overload == 1 ? node.maxSize(bound, code) : node.maxSize(bound, code, message);
    }

    @ParameterizedTest(name = "{0}, min={1}, bound={2}, overload={3}, field={4}")
    @MethodSource("pendingSizeInputs")
    void givenEveryContainerKindWhenApplyingSizeConstraintsThenPreservesInclusiveBoundsNullFailuresAndWholeNodePaths(
            PendingSizeCase<?> example,
            boolean minimum,
            int bound,
            int overload,
            boolean field
    ) {
        example.verify(minimum, bound, overload, field);
    }

    private static Stream<Arguments> pendingSizeInputs() {
        return pendingSizeCases().flatMap(
                example -> Stream.of(false, true)
                        .flatMap(
                                minimum -> Stream.of(0, 1, 2, 3, Integer.MAX_VALUE)
                                        .flatMap(
                                                bound -> Stream.of(0, 1, 2)
                                                        .flatMap(
                                                                overload -> Stream.of(false, true)
                                                                        .map(
                                                                                field -> Arguments.of(
                                                                                        example,
                                                                                        minimum,
                                                                                        bound,
                                                                                        overload,
                                                                                        field
                                                                                )
                                                                        )
                                                        )
                                        )
                        )
        );
    }

    @ParameterizedTest(name = "{0}, min={1}, overload={2}")
    @MethodSource("pendingNegativeSizeBounds")
    void givenANegativeSizeBoundWhenConfiguringAnyContainerThenRejectsItAndKeepsTheBuilderUsable(
            PendingSizeCase<?> example,
            boolean minimum,
            int overload
    ) {
        Validator.ContainerSizeRules<?, ?> node = example.factory.get();
        for (int bound : new int[] { -1, -10, Integer.MIN_VALUE })
            assertThrows(
                    RuntimeException.class,
                    () -> registerPendingSize(node, minimum, bound, overload, "code", "Message")
            );
        assertTrue(node.build().validate(null).isEmpty());
        node.notNull();
        assertSingleErrorAt(node.build().validate(null), "#", "notNull");
    }

    private static Stream<Arguments> pendingNegativeSizeBounds() {
        return pendingSizeCases().flatMap(
                example -> Stream.of(false, true)
                        .flatMap(
                                minimum -> Stream.of(0, 1, 2)
                                        .map(overload -> Arguments.of(example, minimum, overload))
                        )
        );
    }

    @Test
    void givenSizeAndMemberConstraintsOnOneIterableWhenValidatingThenExtractsOnceAndRetainsIndependentWholeAndMemberErrors() {
        AtomicInteger extractions = new AtomicInteger();
        Validator<RemainingFields> validator = Validator.builder(RemainingFields.class)
                .iterableField("items", input -> {
                    extractions.incrementAndGet();
                    return input.v15();
                },
                        items -> items.minSize(3)
                                .maxSize(1)
                                .validateEach(member -> member.rule("member.invalid", value -> false))
                )
                .build();
        assertErrorsAt(
                validator.validate(new RemainingFields(false)),
                "#.items [minSize]",
                "#.items [maxSize]",
                "#.items[0] [member.invalid]",
                "#.items[1] [member.invalid]"
        );
        assertEquals(1, extractions.get());
        assertErrorsAt(
                validator.validate(new RemainingFields(true)),
                "#.items [minSize]",
                "#.items [maxSize]",
                "#.items [validation.skipped]"
        );
        assertEquals(2, extractions.get());
        assertSingleErrorAt(validator.validate(null), "#.items", "validation.skipped");
        assertEquals(2, extractions.get());
    }

    @ParameterizedTest(name = "minimum={0}, jvmError={1}")
    @MethodSource("pendingSizeFailureKinds")
    void givenAContainerSizeOperationThatThrowsWhenValidatingThenRecordsRuntimeFailureAndPropagatesJvmErrors(
            boolean minimum,
            boolean jvmError
    ) {
        Throwable failure = jvmError ? new AssertionError("Size failed") : new IllegalStateException("Size failed");
        Iterable<String> input = () -> {
            if (failure instanceof Error)
                throw (Error) failure;
            throw (RuntimeException) failure;
        };
        Validator<Object> template = Validator.builder(Object.class)
                .iterableField(
                        "items",
                        value -> input,
                        items -> registerPendingSize(items, minimum, 1, 0, "unused", "Unused")
                )
                .rule("outside", value -> false)
                .build();
        if (jvmError)
            assertSame(failure, assertThrows(AssertionError.class, () -> template.validate(new Object())));
        else
            assertErrorsAt(template.validate(new Object()), "#.items [validation.executionFailed]", "# [outside]");
    }

    private static Stream<Arguments> pendingSizeFailureKinds() {
        return Stream.of(false, true)
                .flatMap(minimum -> Stream.of(false, true).map(error -> Arguments.of(minimum, error)));
    }

    private static final Instant PENDING_NOW = Instant.parse("2030-06-15T12:30:00Z");

    private static final Clock PENDING_CLOCK = Clock.fixed(PENDING_NOW, ZoneOffset.UTC);

    private enum PendingTimeRule {
        AFTER("after"),
        PAST("past"),
        PAST_OR_PRESENT("pastOrPresent"),
        FUTURE("future"),
        FUTURE_OR_PRESENT("futureOrPresent");

        private final String code;

        PendingTimeRule(String code) {
            this.code = code;
        }
    }

    private static final class PendingTimeCase<T extends TemporalAccessor> {
        private final String name;

        private final T bound;

        private final List<T> inputs;

        private final Supplier<Validator.TemporalRules<T, ?>> factory;

        private PendingTimeCase(String name, T bound, List<T> inputs, Supplier<Validator.TemporalRules<T, ?>> factory) {
            this.name = name;
            this.bound = bound;
            this.inputs = inputs;
            this.factory = factory;
        }

        private void verify(PendingTimeRule rule, int overload, boolean field) {
            Validator.TemporalRules<T, ?> node = factory.get();
            assertSame(node, node.clock(PENDING_CLOCK));
            assertSame(node, registerPendingTime(node, rule, bound, overload, " #.time.custom[1] ", "\t \n"));
            Validator<T> template = node.build();
            for (int i = 0; i < inputs.size(); i++) {
                boolean passes;
                switch (rule) {
                    case AFTER:
                    case FUTURE:
                        passes = i == 3;
                        break;
                    case PAST:
                        passes = i == 1;
                        break;
                    case PAST_OR_PRESENT:
                        passes = i == 1 || i == 2 || i == 4;
                        break;
                    case FUTURE_OR_PRESENT:
                        passes = i == 2 || i == 3 || i == 4;
                        break;
                    default:
                        throw new AssertionError(rule);
                }
                List<ValidationError> errors = pendingErrorsAt(template, field, inputs.get(i));
                if (passes)
                    assertTrue(errors.isEmpty());
                else {
                    ValidationError error = assertSingleErrorAt(
                            errors,
                            field ? "#.value" : "#",
                            overload == 0 ? rule.code : " #.time.custom[1] "
                    );
                    assertEquals(
                            rule == PendingTimeRule.AFTER ? Collections.singletonMap("after", bound)
                                    : Collections.emptyMap(),
                            error.getAttributes()
                    );
                    assertImmutableAttributes(error);
                    if (overload == 2)
                        assertEquals("\t \n", error.getMessage());
                    else
                        assertNonblankMessage(error);
                }
            }
            assertNoConfigurationState(template);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static <T extends TemporalAccessor> Object registerPendingTime(
            Validator.TemporalRules<T, ?> node,
            PendingTimeRule rule,
            T bound,
            int overload,
            String code,
            String message
    ) {
        switch (rule) {
            case AFTER:
                return overload == 0 ? node.after(bound)
                        : overload == 1 ? node.after(bound, code) : node.after(bound, code, message);
            case PAST:
                return overload == 0 ? node.past() : overload == 1 ? node.past(code) : node.past(code, message);
            case PAST_OR_PRESENT:
                return overload == 0 ? node.pastOrPresent()
                        : overload == 1 ? node.pastOrPresent(code) : node.pastOrPresent(code, message);
            case FUTURE:
                return overload == 0 ? node.future() : overload == 1 ? node.future(code) : node.future(code, message);
            case FUTURE_OR_PRESENT:
                return overload == 0 ? node.futureOrPresent()
                        : overload == 1 ? node.futureOrPresent(code) : node.futureOrPresent(code, message);
            default:
                throw new AssertionError(rule);
        }
    }

    @ParameterizedTest(name = "{0}, {1}, overload={2}, field={3}")
    @MethodSource("pendingTemporalInputs")
    void givenEveryTemporalRepresentationWhenApplyingAfterAndRelativeRulesThenUsesStrictOrInclusiveOrderingAndOwnNullErrors(
            PendingTimeCase<?> example,
            PendingTimeRule rule,
            int overload,
            boolean field
    ) {
        example.verify(rule, overload, field);
    }

    private static Stream<Arguments> pendingTemporalInputs() {
        return pendingTimeCases()
                .flatMap(
                        example -> Stream.of(PendingTimeRule.values())
                                .flatMap(
                                        rule -> Stream.of(0, 1, 2)
                                                .flatMap(
                                                        overload -> Stream.of(false, true)
                                                                .map(
                                                                        field -> Arguments
                                                                                .of(example, rule, overload, field)
                                                                )
                                                )
                                )
                );
    }

    private static Stream<PendingTimeCase<?>> pendingTimeCases() {
        LocalDate date = LocalDate.of(2030, 6, 15);
        LocalDateTime dateTime = LocalDateTime.of(2030, 6, 15, 12, 30);
        OffsetDateTime offset = PENDING_NOW.atOffset(ZoneOffset.UTC);
        ZonedDateTime zoned = PENDING_NOW.atZone(ZoneOffset.UTC);
        return Stream.of(
                new PendingTimeCase<Instant>(
                        "Instant", PENDING_NOW,
                        Arrays.asList(
                                null,
                                PENDING_NOW.minusNanos(1),
                                PENDING_NOW,
                                PENDING_NOW.plusNanos(1),
                                PENDING_NOW
                        ), ValidatorTest::pendingInstantBuilder
                ),
                new PendingTimeCase<LocalDate>(
                        "LocalDate", date, Arrays.asList(null, date.minusDays(1), date, date.plusDays(1), date), () -> {
                            AtomicReference<Validator.TemporalRules<LocalDate, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .localDateField("t", RemainingFields::v27, node::set);
                            return node.get();
                        }
                ),
                new PendingTimeCase<LocalDateTime>(
                        "LocalDateTime", dateTime,
                        Arrays.asList(null, dateTime.minusNanos(1), dateTime, dateTime.plusNanos(1), dateTime), () -> {
                            AtomicReference<Validator.TemporalRules<LocalDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .localDateTimeField("t", RemainingFields::v28, node::set);
                            return node.get();
                        }
                ),
                new PendingTimeCase<OffsetDateTime>(
                        "OffsetDateTime", offset,
                        Arrays.asList(
                                null,
                                offset.minusNanos(1),
                                offset,
                                offset.plusNanos(1),
                                offset.withOffsetSameInstant(ZoneOffset.ofHoursMinutes(5, 30))
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<OffsetDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .offsetDateTimeField("t", RemainingFields::v29, node::set);
                            return node.get();
                        }
                ),
                new PendingTimeCase<ZonedDateTime>(
                        "ZonedDateTime", zoned,
                        Arrays.asList(
                                null,
                                zoned.minusNanos(1),
                                zoned,
                                zoned.plusNanos(1),
                                zoned.withZoneSameInstant(ZoneId.of("Asia/Kolkata"))
                        ), () -> {
                            AtomicReference<Validator.TemporalRules<ZonedDateTime, ?>> node = new AtomicReference<>();
                            Validator.builder(RemainingFields.class)
                                    .zonedDateTimeField("t", RemainingFields::v30, node::set);
                            return node.get();
                        }
                )
        );
    }

    private static Validator.TemporalValidatorBuilder<Instant> pendingInstantBuilder() {
        AtomicReference<Validator.TemporalValidatorBuilder<Instant>> node = new AtomicReference<>();
        Validator.builder(RemainingFields.class).instantField("t", RemainingFields::v26, node::set);
        return node.get();
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("pendingTemporalBounds")
    void givenANullAfterBoundWhenConfiguringThenRejectsItAndLeavesTheBuilderUsable(
            PendingTimeCase<?> example,
            int overload
    ) {
        verifyPendingAfterBound(example, overload);
    }

    private static <T extends TemporalAccessor> void verifyPendingAfterBound(PendingTimeCase<T> example, int overload) {
        Validator.TemporalRules<T, ?> node = example.factory.get();
        assertThrows(
                RuntimeException.class,
                () -> registerPendingTime(node, PendingTimeRule.AFTER, null, overload, "code", "Message")
        );
        assertTrue(node.build().validate(null).isEmpty());
    }

    private static Stream<Arguments> pendingTemporalBounds() {
        return pendingTimeCases()
                .flatMap(example -> Stream.of(0, 1, 2).map(overload -> Arguments.of(example, overload)));
    }

    @Test
    void givenAClockChangedBetweenBuildsWhenValidatingThenKeepsEachTemplatesClockAndRejectsNullWithoutLosingThePreviousSetting() {
        Validator.TemporalValidatorBuilder<Instant> node = pendingInstantBuilder();
        assertSame(node, node.clock(PENDING_CLOCK));
        node.pastOrPresent().futureOrPresent();
        Validator<Instant> first = node.build();
        assertThrows(RuntimeException.class, () -> node.clock(null));
        assertTrue(node.build().validate(PENDING_NOW).isEmpty());
        node.clock(Clock.fixed(PENDING_NOW.plusSeconds(1), ZoneOffset.UTC));
        Validator<Instant> second = node.build();
        assertTrue(first.validate(PENDING_NOW).isEmpty());
        assertSingleErrorAt(second.validate(PENDING_NOW), "#", "futureOrPresent");
        assertTrue(second.validate(PENDING_NOW.plusSeconds(1)).isEmpty());
        assertSingleErrorAt(first.validate(PENDING_NOW.plusSeconds(1)), "#", "pastOrPresent");
        assertNoConfigurationState(first);
        assertNoConfigurationState(second);
    }

    private static final class CountingValidationClock extends Clock {
        private final Instant first;

        private final Duration step;

        private final ZoneId zone;

        private final AtomicInteger reads;

        private CountingValidationClock(Instant first, Duration step, ZoneId zone) {
            this(first, step, zone, new AtomicInteger());
        }

        private CountingValidationClock(Instant first, Duration step, ZoneId zone, AtomicInteger reads) {
            this.first = first;
            this.step = step;
            this.zone = zone;
            this.reads = reads;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new CountingValidationClock(first, step, zone, reads);
        }

        @Override
        public Instant instant() {
            return first.plus(step.multipliedBy(reads.getAndIncrement()));
        }
    }

    @Test
    void givenNestedIncludedGuardedAlternativeCollectionAndOptionalValidatorsWhenValidatingThenCapturesOneEntrypointInstantForTheEntireCall() {
        CountingValidationClock rootClock = new CountingValidationClock(
                PENDING_NOW, Duration.ofSeconds(1), ZoneOffset.UTC
        );
        CountingValidationClock nestedClock = new CountingValidationClock(
                PENDING_NOW.plusSeconds(100), Duration.ZERO, ZoneOffset.UTC
        );
        Validator<Instant> shared = pendingInstantBuilder().clock(nestedClock)
                .pastOrPresent()
                .futureOrPresent()
                .build();
        Validator<Instant> parent = Validator.builder(Instant.class)
                .clock(rootClock)
                .instantField("direct", Function.identity(), time -> time.pastOrPresent().futureOrPresent())
                .field("included", Function.identity(), node -> node.include(shared))
                .onlyIf(
                        value -> true,
                        scope -> scope.field("guarded", Function.identity(), node -> node.include(shared))
                )
                .iterableField(
                        "many",
                        value -> Arrays.asList(value, value),
                        items -> items.validateEach(item -> item.include(shared))
                )
                .optionalField(
                        "optional",
                        Optional::of,
                        optional -> optional.presentValue(value -> value.include(shared))
                )
                .anyOf(
                        options -> options.option(scope -> scope.rule("first.failed", value -> false))
                                .option(
                                        scope -> scope
                                                .field("choice", Function.identity(), time -> time.include(shared))
                                )
                )
                .build();
        assertEquals(0, rootClock.reads.get());
        assertEquals(0, nestedClock.reads.get());
        assertTrue(parent.validate(PENDING_NOW).isEmpty());
        assertEquals(1, rootClock.reads.get());
        assertEquals(0, nestedClock.reads.get());
        assertTrue(parent.validate(PENDING_NOW.plusSeconds(1)).isEmpty());
        assertEquals(2, rootClock.reads.get());
        assertEquals(0, nestedClock.reads.get());
        assertTrue(shared.validate(PENDING_NOW.plusSeconds(100)).isEmpty());
        assertEquals(1, nestedClock.reads.get());
        assertNoConfigurationState(parent);
    }

    @Test
    void givenReentrantValidationWithADifferentClockWhenTheInnerCallReturnsThenKeepsTheOuterInstantAndSinkIndependent() {
        CountingValidationClock outerClock = new CountingValidationClock(
                PENDING_NOW, Duration.ofSeconds(1), ZoneOffset.UTC
        );
        CountingValidationClock innerClock = new CountingValidationClock(
                PENDING_NOW.plusSeconds(100), Duration.ZERO, ZoneOffset.UTC
        );
        Validator<Instant> inner = pendingInstantBuilder().clock(innerClock).pastOrPresent().futureOrPresent().build();
        Validator<Instant> outer = pendingInstantBuilder().clock(outerClock)
                .custom((value, errors) -> {
                    assertTrue(inner.validate(PENDING_NOW.plusSeconds(100)).isEmpty());
                    errors.field("report").add("outer.report", "Reported");
                })
                .pastOrPresent()
                .futureOrPresent()
                .build();
        assertSingleErrorAt(outer.validate(PENDING_NOW), "#.report", "outer.report");
        assertEquals(1, outerClock.reads.get());
        assertEquals(1, innerClock.reads.get());
    }

    @Test
    void givenNoConstraintsOrAFalseGuardWhenValidatingThenStillCapturesOneInstantPerPublicValidationAndAcceptsANullRoot() {
        CountingValidationClock clock = new CountingValidationClock(PENDING_NOW, Duration.ZERO, ZoneOffset.UTC);
        Validator<Object> empty = Validator.builder(Object.class).clock(clock).build();
        assertTrue(empty.validate(null).isEmpty());
        assertEquals(1, clock.reads.get());
        Validator<Instant> guarded = pendingInstantBuilder().clock(clock)
                .onlyIf(value -> false, scope -> scope.past())
                .build();
        assertTrue(guarded.validate(null).isEmpty());
        assertEquals(2, clock.reads.get());
    }

    @ParameterizedTest(name = "zone={0}, instant={1}")
    @MethodSource("pendingClockZones")
    void givenAClockZoneAtDateBoundariesAndDstTransitionsWhenValidatingThenConvertsTheSameCapturedInstantForAllTemporalTypes(
            String zoneName,
            String instantText
    ) {
        ZoneId zone = ZoneId.of(zoneName);
        Instant instant = Instant.parse(instantText);
        Clock clock = Clock.fixed(instant, zone);
        LocalDate date = instant.atZone(zone).toLocalDate();
        LocalDateTime dateTime = LocalDateTime.ofInstant(instant, zone);
        OffsetDateTime offset = OffsetDateTime.ofInstant(instant, zone);
        ZonedDateTime zoned = ZonedDateTime.ofInstant(instant, zone);
        Validator<Object> template = Validator.builder(Object.class)
                .clock(clock)
                .instantField("instant", value -> instant, time -> time.pastOrPresent().futureOrPresent())
                .localDateField("date", value -> date, time -> time.pastOrPresent().futureOrPresent())
                .localDateTimeField("local", value -> dateTime, time -> time.pastOrPresent().futureOrPresent())
                .offsetDateTimeField("offset", value -> offset, time -> time.pastOrPresent().futureOrPresent())
                .zonedDateTimeField("zoned", value -> zoned, time -> time.pastOrPresent().futureOrPresent())
                .build();
        assertTrue(template.validate(new Object()).isEmpty());
    }

    private static Stream<Arguments> pendingClockZones() {
        return Stream.of(
                Arguments.of("Asia/Kolkata", "2030-01-01T23:30:00Z"),
                Arguments.of("America/New_York", "2020-03-08T07:00:00Z"),
                Arguments.of("America/New_York", "2020-11-01T06:30:00Z")
        );
    }

    @Test
    void givenZonedTimesDuringAnOverlapWhenApplyingRelativeRulesThenComparesInstantsRatherThanEqualLocalClockText() {
        ZoneId zone = ZoneId.of("America/New_York");
        Instant instant = Instant.parse("2020-11-01T06:30:00Z");
        ZonedDateTime earlier = ZonedDateTime.parse("2020-11-01T01:30:00-04:00[America/New_York]");
        AtomicReference<Validator.TemporalValidatorBuilder<ZonedDateTime>> node = new AtomicReference<>();
        Validator.builder(ZonedDateTime.class).zonedDateTimeField("time", Function.identity(), node::set);
        Validator<ZonedDateTime> past = node.get().clock(Clock.fixed(instant, zone)).past().build();
        assertTrue(past.validate(earlier).isEmpty());
        assertSingleErrorAt(past.validate(instant.atZone(zone)), "#", "past");
        Validator<ZonedDateTime> future = node.get().future().build();
        assertSingleErrorAt(future.validate(earlier), "#", "future");
    }

    @Test
    void givenRelativeConstraintsWithAnAnyOfFallbackWhenValidatingThenKeepsTimeFailureDiagnosticsAndStopsOnlyOnSuccess() {
        Validator<Instant> shared = pendingInstantBuilder().past().build();
        Validator<Instant> template = pendingInstantBuilder().clock(PENDING_CLOCK)
                .anyOf(
                        options -> options.option(scope -> scope.include(shared))
                                .option(scope -> scope.future())
                )
                .build();
        ValidationError error = assertSingleErrorAt(
                pendingErrorsAt(template, true, PENDING_NOW),
                "#.value",
                "anyOf.unsatisfied"
        );
        assertSingleErrorAt(anyOfOptionErrors(error, 0), "#.value", "past");
        assertSingleErrorAt(anyOfOptionErrors(error, 1), "#.value", "future");
        assertAnyOfDiagnosticsImmutable(error);
        assertTrue(template.validate(PENDING_NOW.plusNanos(1)).isEmpty());
        assertTrue(template.validate(PENDING_NOW.minusNanos(1)).isEmpty());
    }

    @Test
    void givenOneRelativeTemplateSharedAcrossThreadsWhenValidatingThenCapturesOneClockReadingPerCallAndKeepsResultsIsolated()
            throws Exception {
        CountingValidationClock clock = new CountingValidationClock(PENDING_NOW, Duration.ZERO, ZoneOffset.UTC);
        CyclicBarrier barrier = new CyclicBarrier(4);
        Validator<Instant> template = pendingInstantBuilder().clock(clock)
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                })
                .pastOrPresent()
                .rule(value -> {
                    awaitConcurrentValidation(barrier);
                    return true;
                })
                .build();
        assertConcurrentResults(
                template,
                Arrays.asList(null, PENDING_NOW.minusNanos(1), PENDING_NOW, PENDING_NOW.plusNanos(1)),
                new String[][] { { "# [pastOrPresent]" }, {}, {}, { "# [pastOrPresent]" } }
        );
        assertEquals(4 * CONCURRENT_VALIDATIONS_PER_INPUT, clock.reads.get());
    }

    @Test
    void givenTheDefaultClockWhenValidatingExtremeInstantsThenSupportsRelativeRulesWithoutExplicitClockConfiguration() {
        assertTrue(pendingInstantBuilder().past().build().validate(Instant.MIN).isEmpty());
        assertTrue(pendingInstantBuilder().future().build().validate(Instant.MAX).isEmpty());
    }

    private interface PendingConfiguration {
        Validator<?> configure(int overload, String code, String message);
    }

    private static final class PendingConfigurationCase {
        private final String name;

        private final PendingConfiguration configure;

        private PendingConfigurationCase(String name, PendingConfiguration configure) {
            this.name = name;
            this.configure = configure;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    @ParameterizedTest(name = "{0}, overload={1}, {2}")
    @MethodSource("pendingInvalidMetadata")
    void givenInvalidMetadataForAnyRemainingConstraintWhenConfiguringThenRejectsItBeforeValidation(
            PendingConfigurationCase example,
            int overload,
            String description,
            String code,
            String message
    ) {
        assertThrows(RuntimeException.class, () -> example.configure.configure(overload, code, message), description);
    }

    private static Stream<Arguments> pendingInvalidMetadata() {
        return pendingConfigurationCases().flatMap(example -> {
            List<Arguments> cases = new ArrayList<>();
            String[] invalidCodes = { null, "", " ", "\t\r\n", "\u2003", "\u3000" };
            for (int overload = 1; overload <= 2; overload++)
                for (int index = 0; index < invalidCodes.length; index++)
                    cases.add(Arguments.of(example, overload, "invalid code " + index, invalidCodes[index], "Message"));
            cases.add(Arguments.of(example, 2, "null message", "constraint.custom", null));
            return cases.stream();
        });
    }

    private static Stream<PendingConfigurationCase> pendingConfigurationCases() {
        List<PendingConfigurationCase> cases = new ArrayList<>();
        cases.add(new PendingConfigurationCase("isDigit", (overload, code, message) -> {
            Validator.CharacterValidatorBuilder node = pendingCharacterBuilder();
            registerPendingDigit(node, overload, code, message);
            return node.build();
        }));
        pendingNumericCases().forEach(example -> addNumericConfigurationCases(cases, example));
        cases.add(new PendingConfigurationCase("digits", (overload, code, message) -> {
            Validator.DecimalValidatorBuilder node = pendingDecimalBuilder();
            registerPendingDigits(node, 3, 2, overload, code, message);
            return node.build();
        }));
        cases.add(new PendingConfigurationCase("noneOf", (overload, code, message) -> {
            Validator.EnumValidatorBuilder<RemainingState> node = pendingEnumBuilder();
            registerPendingNoneOf(node, Arrays.asList(null, RemainingState.OTHER), overload, code, message);
            return node.build();
        }));
        pendingSizeCases().forEach(example -> {
            for (boolean minimum : new boolean[] { false, true })
                cases.add(
                        new PendingConfigurationCase(
                                example.name + (minimum ? " minSize" : " maxSize"), (overload, code, message) -> {
                                    Validator.ContainerSizeRules<?, ?> node = example.factory.get();
                                    registerPendingSize(node, minimum, 1, overload, code, message);
                                    return node.build();
                                }
                        )
                );
        });
        pendingTimeCases().forEach(example -> addTimeConfigurationCases(cases, example));
        return cases.stream();
    }

    private static <N extends Number> void addNumericConfigurationCases(
            List<PendingConfigurationCase> cases,
            PendingNumericCase<N> example
    ) {
        for (PendingNumericRule rule : PendingNumericRule.values())
            cases.add(new PendingConfigurationCase(example.name + " " + rule.code, (overload, code, message) -> {
                Validator.NumericRules<N, ?> node = example.factory.get();
                registerPendingNumeric(node, rule, overload, example.lower, example.upper, code, message);
                return node.build();
            }));
    }

    private static <T extends TemporalAccessor> void addTimeConfigurationCases(
            List<PendingConfigurationCase> cases,
            PendingTimeCase<T> example
    ) {
        for (PendingTimeRule rule : PendingTimeRule.values())
            cases.add(new PendingConfigurationCase(example.name + " " + rule.code, (overload, code, message) -> {
                Validator.TemporalRules<T, ?> node = example.factory.get();
                registerPendingTime(node, rule, example.bound, overload, code, message);
                return node.build();
            }));
    }

    @ParameterizedTest(name = "{0}, {1}")
    @MethodSource("pendingMethodContracts")
    void givenEachPendingMethodWhenInspectingItsPublicContractThenDeclaresItOnTheRightCapabilityAndReturnsTheMatchingSelfType(
            Class<?> capability,
            String method,
            Class<?>[] parameters,
            int selfIndex
    ) throws NoSuchMethodException {
        Method declared = capability.getDeclaredMethod(method, parameters);
        assertTrue(Modifier.isPublic(capability.getModifiers()));
        assertTrue(capability.isInterface());
        assertEquals(capability.getTypeParameters()[selfIndex], declared.getGenericReturnType());
        if ("noneOf".equals(method)) {
            ParameterizedType values = (ParameterizedType) declared.getGenericParameterTypes()[0];
            WildcardType accepted = (WildcardType) values.getActualTypeArguments()[0];
            assertArrayEquals(new Type[] { capability.getTypeParameters()[0] }, accepted.getUpperBounds());
            assertEquals(0, accepted.getLowerBounds().length);
        }
        if (!"clock".equals(method))
            assertThrows(NoSuchMethodException.class, () -> Validator.NodeBuilder.class.getMethod(method, parameters));
    }

    private static Stream<Arguments> pendingMethodContracts() {
        List<Arguments> methods = new ArrayList<>();
        for (int overload = 0; overload < 3; overload++) {
            addPendingMethod(methods, Validator.CharRules.class, "isDigit", overload, 0);
            addPendingMethod(methods, Validator.DecimalDigitsRules.class, "digits", overload, 0, int.class, int.class);
            addPendingMethod(methods, Validator.ForbiddenValuesRules.class, "noneOf", overload, 1, Collection.class);
            for (PendingNumericRule rule : PendingNumericRule.values()) {
                if (rule == PendingNumericRule.MAX)
                    addPendingMethod(methods, Validator.NumericRules.class, rule.code, overload, 1, Number.class);
                else if (rule == PendingNumericRule.BETWEEN)
                    addPendingMethod(
                            methods,
                            Validator.NumericRules.class,
                            rule.code,
                            overload,
                            1,
                            Number.class,
                            Number.class
                    );
                else
                    addPendingMethod(methods, Validator.NumericRules.class, rule.code, overload, 1);
            }
            for (String method : Arrays.asList("minSize", "maxSize"))
                addPendingMethod(methods, Validator.ContainerSizeRules.class, method, overload, 1, int.class);
            for (PendingTimeRule rule : PendingTimeRule.values()) {
                if (rule == PendingTimeRule.AFTER)
                    addPendingMethod(
                            methods,
                            Validator.TemporalRules.class,
                            rule.code,
                            overload,
                            1,
                            TemporalAccessor.class
                    );
                else
                    addPendingMethod(methods, Validator.TemporalRules.class, rule.code, overload, 1);
            }
        }
        methods.add(Arguments.of(Validator.NodeBuilder.class, "clock", new Class<?>[] { Clock.class }, 1));
        assertEquals(49, methods.size(), "Every remaining phase has a public method contract case");
        return methods.stream();
    }

    private static void addPendingMethod(
            List<Arguments> cases,
            Class<?> capability,
            String name,
            int overload,
            int selfIndex,
            Class<?>... required
    ) {
        List<Class<?>> parameters = new ArrayList<>(Arrays.asList(required));
        for (int index = 0; index < overload; index++)
            parameters.add(String.class);
        cases.add(Arguments.of(capability, name, parameters.toArray(new Class<?>[0]), selfIndex));
    }

    @Test
    void givenTheCommonClockOperationWhenInspectingImplementationThenSharesOneFinalTypedMethodAndPreservesEveryFacade()
            throws NoSuchMethodException {
        Method clock = Validator.AbstractNodeBuilder.class.getDeclaredMethod("clock", Clock.class);
        assertTrue(Modifier.isPublic(clock.getModifiers()));
        assertTrue(Modifier.isFinal(clock.getModifiers()));
        assertEquals(Validator.AbstractNodeBuilder.class.getTypeParameters()[1], clock.getGenericReturnType());
        Validator.Builder<Object> root = Validator.builder(Object.class);
        assertSame(root, root.clock(PENDING_CLOCK));
        Validator.StringValidatorBuilder string = capturedStringBuilder();
        assertSame(string, string.clock(PENDING_CLOCK));
        Validator.CharacterValidatorBuilder character = pendingCharacterBuilder();
        assertSame(character, character.clock(PENDING_CLOCK));
        Validator.DecimalValidatorBuilder decimal = pendingDecimalBuilder();
        assertSame(decimal, decimal.clock(PENDING_CLOCK));
        Validator.EnumValidatorBuilder<RemainingState> enumeration = pendingEnumBuilder();
        assertSame(enumeration, enumeration.clock(PENDING_CLOCK));
        pendingSizeCases().forEach(example -> {
            Validator.ContainerSizeRules<?, ?> node = example.factory.get();
            assertSame(node, node.clock(PENDING_CLOCK));
        });
        assertThrows(RuntimeException.class, () -> root.clock(null));
        assertTrue(root.build().validate(null).isEmpty());
    }

    @Test
    void givenAllRemainingCapabilitiesWhenCompilingThenPreservesTypedCompositionAcrossScalarContainerAndTemporalBuilders()
            throws IOException {
        String source = builderInterfaceClientSource(
                "enum State { READY, OTHER }\n"
                        + "static <T,B extends Validator.NodeBuilder<T,B>> B clock(B node, java.time.Clock clock) { return node.clock(clock); }\n"
                        + "static void configure() {\n"
                        + " java.util.Collection<? extends State> forbidden = java.util.Arrays.asList(State.OTHER);\n"
                        + " Validator.Builder<Person> root = clock(Validator.builder(Person.class), java.time.Clock.systemUTC());\n"
                        + " root.charField(\"digit\", value -> '0', digit -> { Validator.CharacterValidatorBuilder same = digit.isDigit().isDigit(\"code\").isDigit(\"code\",\"Message\").oneOf(java.util.Arrays.asList('0')); });\n"
                        + " root.intField(\"n\", value -> 1, n -> { Validator.NumericValidatorBuilder<Integer> same = n.max(9).max(9,\"c\").max(9,\"c\",\"m\").between(0,9).between(0,9,\"c\").between(0,9,\"c\",\"m\").positive().positive(\"c\").positive(\"c\",\"m\").positiveOrZero().positiveOrZero(\"c\").positiveOrZero(\"c\",\"m\").negative().negative(\"c\").negative(\"c\",\"m\").negativeOrZero().negativeOrZero(\"c\").negativeOrZero(\"c\",\"m\").onlyIf(v->true, scope -> scope.max(9)).anyOf(options -> options.option(scope -> scope.between(0,9))); });\n"
                        + " root.decimalField(\"d\", value -> java.math.BigDecimal.ONE, d -> { Validator.DecimalValidatorBuilder same = d.digits(3,2).digits(3,2,\"c\").digits(3,2,\"c\",\"m\").max(java.math.BigDecimal.TEN); });\n"
                        + " root.enumField(\"e\", value -> State.READY, e -> { Validator.EnumValidatorBuilder<State> same = e.noneOf(forbidden).noneOf(java.util.Collections.<State>emptyList(),\"c\").noneOf(java.util.Arrays.asList(State.OTHER),\"c\",\"m\").oneOf(java.util.Arrays.asList(State.READY)); });\n"
                        + " root.iterableField(\"items\", value -> java.util.Arrays.asList(1,2), items -> items.minSize(0).minSize(0,\"c\").minSize(0,\"c\",\"m\").maxSize(9).maxSize(9,\"c\").maxSize(9,\"c\",\"m\").validateEach(value -> value.notNull()));\n"
                        + " root.charArrayField(\"digits\", value -> new char[]{'0'}, items -> items.validateEach(digit -> digit.isDigit()));\n"
                        + " root.optionalDoubleField(\"optional\", value -> java.util.OptionalDouble.of(1), optional -> optional.presentValue(n -> n.max(9d).positive()));\n"
                        + " root.instantField(\"t\", value -> java.time.Instant.EPOCH, t -> { Validator.TemporalValidatorBuilder<java.time.Instant> same = t.after(java.time.Instant.MIN).after(java.time.Instant.MIN,\"c\").after(java.time.Instant.MIN,\"c\",\"m\").past().past(\"c\").past(\"c\",\"m\").pastOrPresent().pastOrPresent(\"c\").pastOrPresent(\"c\",\"m\").future().future(\"c\").future(\"c\",\"m\").futureOrPresent().futureOrPresent(\"c\").futureOrPresent(\"c\",\"m\").clock(java.time.Clock.systemUTC()).onlyIf(v->true, scope -> scope.past()).anyOf(options -> options.option(scope -> scope.future())); });\n"
                        + "}\n"
        );
        assertBuilderClientCompilation(source, true, "All 49 methods preserve their facade and current-node types");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pendingInvalidClients")
    void givenAnInvalidRemainingCapabilityClientWhenCompilingThenRejectsWrongNodeBoundsAndCapabilityLeakage(
            String description,
            String source
    ) throws IOException {
        assertBuilderClientCompilation(source, false, description);
    }

    private static Stream<Arguments> pendingInvalidClients() {
        List<Arguments> cases = new ArrayList<>();
        addInvalidBuilderClient(cases, "Object roots have no scalar max", "Validator.builder(Integer.class).max(1);");
        addInvalidBuilderClient(
                cases,
                "Integer max rejects Long bounds",
                "Validator.builder(Person.class).intField(\"n\", p->1, n -> n.max(1L));"
        );
        addInvalidBuilderClient(
                cases,
                "Digits remain exclusive to BigDecimal",
                "Validator.builder(Person.class).doubleField(\"n\", p->1d, n -> n.digits(3,2));"
        );
        addInvalidBuilderClient(
                cases,
                "Boolean has no digit classification",
                "Validator.builder(Person.class).booleanField(\"v\", p->true, v -> v.isDigit());"
        );
        addInvalidBuilderClient(
                cases,
                "Whole containers have no numeric max",
                "Validator.builder(Person.class).intArrayField(\"v\", p->new int[0], v -> v.max(3));"
        );
        addInvalidBuilderClient(
                cases,
                "Generic fields have no minSize",
                "Validator.builder(Person.class).field(\"v\", p->java.util.Collections.emptyList(), v -> v.minSize(1));"
        );
        addInvalidBuilderClient(
                cases,
                "Instant after rejects LocalDate",
                "Validator.builder(Person.class).instantField(\"v\", p->java.time.Instant.EPOCH, v -> v.after(java.time.LocalDate.MIN));"
        );
        addInvalidBuilderClient(
                cases,
                "Clock requires a Clock",
                "Validator.builder(Person.class).clock(java.time.Instant.EPOCH);"
        );
        addInvalidBuilderClient(
                cases,
                "Forbidden values bind the node type",
                "Validator.ForbiddenValuesRules<String, Validator.EnumValidatorBuilder<java.time.DayOfWeek>> wrong = null;"
        );
        addInvalidBuilderClient(
                cases,
                "Decimal digits self type must match BigDecimal",
                "Validator.DecimalDigitsRules<Validator.StringValidatorBuilder> wrong = null;"
        );
        addInvalidBuilderClient(
                cases,
                "Forbidden values reject unrelated element types",
                "Validator.builder(Person.class).enumField(\"e\", p -> java.time.DayOfWeek.MONDAY, e -> e.noneOf(java.util.Arrays.asList(\"MONDAY\")));"
        );
        return cases.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pendingConfigurationCases")
    void givenMetadataOverloadsForEachRemainingConstraintWhenTheyFailThenOnlyExplicitMetadataChangesAndBlankMessagesRemainValid(
            PendingConfigurationCase example
    ) {
        ValidationError defaults = example.configure.configure(0, "unused", "Unused").validate(null).get(0);
        ValidationError coded = example.configure.configure(1, " #.constraint.custom[1] ", "Unused")
                .validate(null)
                .get(0);
        assertNonblankMessage(defaults);
        assertEquals(defaults.getMessage(), coded.getMessage());
        assertEquals(" #.constraint.custom[1] ", coded.getCode());
        assertEquals(defaults.getAttributes(), coded.getAttributes());
        for (String message : Arrays.asList("", " ", "\t\n", "\u2003")) {
            ValidationError rich = example.configure.configure(2, " #.constraint.custom[1] ", message)
                    .validate(null)
                    .get(0);
            assertEquals(message, rich.getMessage());
            assertEquals(coded.getCode(), rich.getCode());
            assertEquals(defaults.getAttributes(), rich.getAttributes());
            assertImmutableAttributes(rich);
        }
    }

    @ParameterizedTest(name = "{0}, overload={1}")
    @MethodSource("pendingNumericBoundConfiguration")
    void givenNumericDomainExtremesWhenApplyingBoundsAndSignsThenAvoidsOverflowNarrowingAndAbsoluteValueTraps(
            PendingNumericCase<?> example,
            int overload
    ) {
        verifyPendingNumericExtremes(example, overload);
    }

    private static <N extends Number> void verifyPendingNumericExtremes(PendingNumericCase<N> example, int overload) {
        String maximum;
        switch (example.name) {
            case "Byte":
                maximum = "127";
                break;
            case "Short":
                maximum = "32767";
                break;
            case "Integer":
                maximum = "2147483647";
                break;
            case "Long":
                maximum = "9223372036854775807";
                break;
            case "Float":
                maximum = "3.4028235E38";
                break;
            case "Double":
                maximum = "1.7976931348623157E308";
                break;
            case "BigInteger":
                maximum = "1000000000000000000000000000000000000000000000000000000000000001";
                break;
            case "BigDecimal":
                maximum = "1E+1000";
                break;
            default:
                throw new AssertionError(example.name);
        }
        String minimum;
        switch (example.name) {
            case "Byte":
                minimum = "-128";
                break;
            case "Short":
                minimum = "-32768";
                break;
            case "Integer":
                minimum = "-2147483648";
                break;
            case "Long":
                minimum = "-9223372036854775808";
                break;
            default:
                minimum = "-" + maximum;
        }
        N floor = example.parse.apply(minimum), ceiling = example.parse.apply(maximum);
        Validator.NumericRules<N, ?> max = example.factory.get();
        registerPendingNumeric(max, PendingNumericRule.MAX, overload, floor, ceiling, "max.custom", "Maximum");
        assertTrue(max.build().validate(floor).isEmpty());
        assertTrue(max.build().validate(ceiling).isEmpty());
        Validator.NumericRules<N, ?> between = example.factory.get();
        registerPendingNumeric(between, PendingNumericRule.BETWEEN, overload, floor, ceiling, "range", "Range");
        assertTrue(between.build().validate(floor).isEmpty());
        assertTrue(between.build().validate(ceiling).isEmpty());
        Validator.NumericRules<N, ?> negative = example.factory.get();
        registerPendingNumeric(
                negative,
                PendingNumericRule.NEGATIVE,
                overload,
                floor,
                ceiling,
                "negative.custom",
                "Negative"
        );
        assertTrue(negative.build().validate(floor).isEmpty());
        assertSingleErrorAt(negative.build().validate(ceiling), "#", overload == 0 ? "negative" : "negative.custom");
        if ("Float".equals(example.name) || "Double".equals(example.name)) {
            N tinyPositive = example.parse.apply("Float".equals(example.name) ? "1.4E-45" : "4.9E-324");
            N tinyNegative = example.parse.apply("Float".equals(example.name) ? "-1.4E-45" : "-4.9E-324");
            Validator.NumericRules<N, ?> positive = example.factory.get();
            positive.positive();
            assertTrue(positive.build().validate(tinyPositive).isEmpty());
            assertSingleErrorAt(positive.build().validate(tinyNegative), "#", "positive");
            assertTrue(negative.build().validate(tinyNegative).isEmpty());
        }
    }

    @Test
    void givenACapturedInstantOutsideLocalDateRangeWhenAValueIsPresentThenReportsExecutionFailureAndContinuesIndependentRules() {
        Validator<LocalDate> template = Validator.builder(LocalDate.class)
                .clock(Clock.fixed(Instant.MAX, ZoneOffset.UTC))
                .localDateField("date", Function.identity(), date -> date.past().rule("child", value -> false))
                .rule("outside", value -> false)
                .build();
        List<ValidationError> errors = template.validate(LocalDate.of(2030, 1, 1));
        assertErrorsAt(errors, "#.date [validation.executionFailed]", "#.date [child]", "# [outside]");
        ValidationError failure = errors.stream()
                .filter(error -> "validation.executionFailed".equals(error.getCode()))
                .findFirst()
                .get();
        assertExceptionDetails(failure, DateTimeException.class, null);
        assertErrorsAt(template.validate(null), "#.date [validation.skipped]", "# [outside]");
    }

    @Test
    void givenANullReachedTemporalValueWhenTheClockCannotConvertToItsLocalTypeThenStillReportsItsOwnConstraintError() {
        AtomicReference<Validator.TemporalValidatorBuilder<LocalDate>> node = new AtomicReference<>();
        Validator.builder(LocalDate.class).localDateField("date", Function.identity(), node::set);
        Validator<LocalDate> template = node.get().clock(Clock.fixed(Instant.MAX, ZoneOffset.UTC)).past().build();
        assertSingleErrorAt(template.validate(null), "#", "past");
    }

    @Test
    void givenAClockWithSubMillisecondPrecisionWhenValidatingRelativeTimesThenPreservesTheExactInstantAndLocalNanoseconds() {
        Instant now = PENDING_NOW.plusNanos(123456789);
        ZoneId zone = ZoneId.of("Asia/Kolkata");
        Validator<Object> template = Validator.builder(Object.class)
                .clock(Clock.fixed(now, zone))
                .instantField("instant", value -> now, time -> time.pastOrPresent().futureOrPresent())
                .localDateTimeField(
                        "local",
                        value -> LocalDateTime.ofInstant(now, zone),
                        time -> time.pastOrPresent().futureOrPresent()
                )
                .offsetDateTimeField(
                        "offset",
                        value -> OffsetDateTime.ofInstant(now, zone),
                        time -> time.pastOrPresent().futureOrPresent()
                )
                .zonedDateTimeField(
                        "zoned",
                        value -> ZonedDateTime.ofInstant(now, zone),
                        time -> time.pastOrPresent().futureOrPresent()
                )
                .build();
        assertTrue(template.validate(new Object()).isEmpty());
    }

    // Full review: compiler portability and additional traversal edge cases.

    @ParameterizedTest(name = "{0}")
    @MethodSource("postJavaEightClients")
    void givenANewerJdkApiWhenCompilingForJavaEightThenRejectsItAfterAnEquivalentJavaEightClientSucceeds(
            String description,
            String javaEight,
            String newerApi
    ) throws IOException {
        assertBuilderClientCompilation(
                builderInterfaceClientSource("static void use() { " + javaEight + " }"),
                true,
                "Java 8 control for " + description
        );
        assertBuilderClientCompilation(
                builderInterfaceClientSource("static void use() { " + newerApi + " }"),
                false,
                description + " must not enter a Java 8 client"
        );
    }

    private static Stream<Arguments> postJavaEightClients() {
        return Stream.of(
                Arguments.of("String.isBlank", "boolean empty = \"\".isEmpty();", "boolean empty = \"\".isBlank();"),
                Arguments.of(
                        "List.of",
                        "java.util.List<String> values = java.util.Collections.singletonList(\"x\");",
                        "java.util.List<String> values = java.util.List.of(\"x\");"
                ),
                Arguments.of("String.repeat", "String value = \"xx\";", "String value = \"x\".repeat(2);")
        );
    }

    @ParameterizedTest(name = "site={0}, jvmError={1}")
    @MethodSource("additionalIteratorFailures")
    void givenIteratorCreationOrTraversalFailureWhenValidatingMembersThenPreservesPriorErrorsAndContinuesOnlyForRuntimeExceptions(
            String site,
            boolean jvmError
    ) {
        Throwable failure = jvmError ? new AssertionError("Iterator failed")
                : new IllegalStateException("Iterator failed");
        AtomicInteger members = new AtomicInteger();
        Iterable<String> input = () -> {
            if ("iterator".equals(site))
                throw auditIteratorFailure(failure);
            return new Iterator<String>() {
                private int index;

                @Override
                public boolean hasNext() {
                    if ("hasNext.before".equals(site) || index > 0 && "hasNext.after".equals(site))
                        throw auditIteratorFailure(failure);
                    return index < 2;
                }

                @Override
                public String next() {
                    if ("next.before".equals(site) || index > 0 && "next.after".equals(site))
                        throw auditIteratorFailure(failure);
                    index++;
                    return "value";
                }
            };
        };
        Validator<Object> validator = Validator.builder(Object.class)
                .iterableField(
                        "items",
                        value -> input,
                        items -> items.validateEach(member -> member.rule("member.invalid", value -> {
                            members.incrementAndGet();
                            return false;
                        }))
                )
                .rule("outside", value -> false)
                .build();
        boolean afterMember = site.endsWith(".after");
        if (jvmError) {
            assertSame(failure, assertThrows(AssertionError.class, () -> validator.validate(new Object())));
        } else {
            List<ValidationError> errors = validator.validate(new Object());
            if (afterMember)
                assertErrorsAt(
                        errors,
                        "#.items[0] [member.invalid]",
                        "#.items [validation.executionFailed]",
                        "# [outside]"
                );
            else
                assertErrorsAt(errors, "#.items [validation.executionFailed]", "# [outside]");
            ValidationError execution = errors.stream()
                    .filter(error -> "validation.executionFailed".equals(error.getCode()))
                    .findFirst()
                    .get();
            assertExceptionDetails(execution, IllegalStateException.class, "Iterator failed");
        }
        assertEquals(afterMember ? 1 : 0, members.get());
    }

    private static RuntimeException auditIteratorFailure(Throwable failure) {
        if (failure instanceof Error)
            throw (Error) failure;
        return (RuntimeException) failure;
    }

    private static Stream<Arguments> additionalIteratorFailures() {
        return Stream.of("iterator", "hasNext.before", "hasNext.after", "next.before", "next.after")
                .flatMap(site -> Stream.of(false, true).map(fatal -> Arguments.of(site, fatal)));
    }

    @Test
    void givenTheSameObjectAtRootAndFiniteDescendantScopesWhenValidatingThenRunsEveryConfiguredRuleAtItsOwnPath() {
        Object value = new Object();
        Validator<Object> validator = Validator.builder(Object.class)
                .rule("root", item -> false)
                .field(
                        "self",
                        Function.identity(),
                        self -> self.rule("self", item -> false)
                                .field("again", Function.identity(), again -> again.rule("again", item -> false))
                )
                .field("alias", Function.identity(), alias -> alias.rule("alias", item -> false))
                .build();
        assertErrorsAt(
                validator.validate(value),
                "# [root]",
                "#.self [self]",
                "#.self.again [again]",
                "#.alias [alias]"
        );
    }

    @Test
    void givenTheSameObjectAtTwoMemberIndexesWhenValidatingThenReportsBothIndexedFailuresWithoutIdentityDeduplication() {
        Object value = new Object();
        Validator<Object> validator = Validator.builder(Object.class)
                .iterableField(
                        "items",
                        item -> Arrays.asList(item, item),
                        items -> items.validateEach(member -> member.rule("member", item -> false))
                )
                .build();
        assertErrorsAt(validator.validate(value), "#.items[0] [member]", "#.items[1] [member]");
    }

    @Test
    void givenAnExpiredSinkTransferredToAnotherThreadAfterValidationWhenUsedThenRejectsReportingAndDerivation()
            throws Exception {
        List<Validator.ErrorSink> captured = new ArrayList<>();
        Validator<Object> validator = Validator.builder(Object.class).custom((value, errors) -> {
            captured.add(errors);
            captured.add(errors.field("child").atIndex(1));
        }).build();
        List<ValidationError> result = validator.validate(new Object());
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                for (Validator.ErrorSink sink : captured) {
                    assertThrows(IllegalStateException.class, () -> sink.add("late", "Late"));
                    assertThrows(IllegalStateException.class, () -> sink.field("late"));
                    assertThrows(IllegalStateException.class, () -> sink.atIndex(0));
                }
            }).get(10, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertTrue(result.isEmpty());
    }

    static class Person {
        String name;

        private final Address address;

        private final int age;

        private final List<String> aliases;

        private Person() {
            this(null, null, 0, Collections.emptyList());
        }

        private Person(Address address) {
            this("Ada", address, 18, Collections.singletonList("Ada"));
        }

        private Person(String name, Address address, int age, List<String> aliases) {
            this.name = name;
            this.address = address;
            this.age = age;
            this.aliases = aliases;
        }

        private String getName() {
            return name;
        }

        private Address getAddress() {
            return address;
        }

        private int getAge() {
            return age;
        }

        private List<String> getAliases() {
            return aliases;
        }
    }

    private static final class Address {
        private final String streetName;

        private Address(String streetName) {
            this.streetName = streetName;
        }

        private String getStreetName() {
            return streetName;
        }
    }
}
