package org.zeplinko.commons.lang.ext.util.validation;

import org.zeplinko.commons.lang.ext.core.MutableContainer;
import org.zeplinko.commons.lang.ext.core.Try;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.*;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class Validator<T> {

    public static final String DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED = "validation.executionFailed";

    public static final String DEFAULT_MESSAGE_MUST_BE_A_LETTER = "Must be a letter";

    public static final String DEFAULT_MESSAGE_MUST_BE_AT_LEAST = "Must be at least";

    public static final String CODE_IS_LETTER = "isLetter";

    public static final String CODE_MIN = "min";

    public static final String CODE_FINITE = "finite";

    public static final String DEFAULT_MESSAGE_MUST_BE_FINITE = "Must be finite";

    public static final String DEFAULT_MESSAGE_MUST_BE_BEFORE = "Must be before";

    public static final String CODE_BEFORE = "before";

    public static final String DEFAULT_MESSAGE_MUST_NOT_BE_EMPTY = "Must not be empty";

    public static final String CODE_NOT_EMPTY = "notEmpty";

    public static final String CODE_IS_DIGIT = "isDigit";

    public static final String DEFAULT_MESSAGE_MUST_BE_A_DIGIT = "Must be a digit";

    public static final String CODE_MAX = "max";

    public static final String CODE_BETWEEN = "between";

    public static final String CODE_POSITIVE = "positive";

    public static final String CODE_POSITIVE_OR_ZERO = "positiveOrZero";

    public static final String CODE_NEGATIVE = "negative";

    public static final String CODE_NEGATIVE_OR_ZERO = "negativeOrZero";

    public static final String DEFAULT_MESSAGE_MUST_BE_POSITIVE = "Must be positive";

    public static final String DEFAULT_MESSAGE_MUST_BE_POSITIVE_OR_ZERO = "Must be positive or zero";

    public static final String DEFAULT_MESSAGE_MUST_BE_NEGATIVE = "Must be negative";

    public static final String DEFAULT_MESSAGE_MUST_BE_NEGATIVE_OR_ZERO = "Must be negative or zero";

    public static final String CODE_DIGITS = "digits";

    public static final String DEFAULT_MESSAGE_TOO_MANY_DECIMAL_DIGITS = "Too many decimal digits";

    public static final String CODE_MIN_SIZE = "minSize";

    public static final String CODE_MAX_SIZE = "maxSize";

    public static final String CODE_AFTER = "after";

    public static final String CODE_PAST = "past";

    public static final String CODE_PAST_OR_PRESENT = "pastOrPresent";

    public static final String CODE_FUTURE = "future";

    public static final String CODE_FUTURE_OR_PRESENT = "futureOrPresent";

    private static final String DEFAULT_CODE_RULE_UNSATISFIED = "rule.unsatisfied";

    private static final String DEFAULT_CODE_ANY_OF_UNSATISFIED = "anyOf.unsatisfied";

    private static final String DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED = "Rule was not satisfied";

    private static final String DEFAULT_MESSAGE_ANY_OF_NOT_SATISFIED = "At least one alternative must be satisfied";

    private static final String DEFAULT_MESSAGE_IS_TRUE = "Must be true";

    private static final String DEFAULT_MESSAGE_IS_FALSE = "Must be false";

    private static final String CODE_NOT_NULL = "notNull";

    private static final String CODE_IS_TRUE = "isTrue";

    private static final String CODE_IS_FALSE = "isFalse";

    private static final String CODE_NOT_BLANK = "notBlank";

    private static final String CODE_MIN_LENGTH = "minLength";

    private static final String CODE_MAX_LENGTH = "maxLength";

    private static final String CODE_MATCHES = "matches";

    private static final String DEFAULT_MESSAGE_NOT_BLANK = "Must not be blank";

    private static final String DEFAULT_MESSAGE_MIN_LENGTH = "Length must be at least ";

    private static final String DEFAULT_MESSAGE_MAX_LENGTH = "Length must be at most ";

    private static final String DEFAULT_MESSAGE_MATCHES = "Must match pattern ";

    private static final NumericAdapter<Byte> BYTE_NUMERIC_ADAPTER = new NumericAdapter<Byte>() {
        @Override
        public int compare(Byte left, Byte right) {
            return Byte.compare(left, right);
        }

        @Override
        public Byte zero() {
            return (byte) 0;
        }
    };

    private static final NumericAdapter<Short> SHORT_NUMERIC_ADAPTER = new NumericAdapter<Short>() {
        @Override
        public int compare(Short left, Short right) {
            return Short.compare(left, right);
        }

        @Override
        public Short zero() {
            return (short) 0;
        }
    };

    private static final NumericAdapter<Integer> INTEGER_NUMERIC_ADAPTER = new NumericAdapter<Integer>() {
        @Override
        public int compare(Integer left, Integer right) {
            return Integer.compare(left, right);
        }

        @Override
        public Integer zero() {
            return 0;
        }
    };

    private static final NumericAdapter<Long> LONG_NUMERIC_ADAPTER = new NumericAdapter<Long>() {
        @Override
        public int compare(Long left, Long right) {
            return Long.compare(left, right);
        }

        @Override
        public Long zero() {
            return 0L;
        }
    };

    private static final NumericAdapter<BigInteger> BIG_INTEGER_NUMERIC_ADAPTER = new NumericAdapter<BigInteger>() {
        @Override
        public int compare(BigInteger left, BigInteger right) {
            return left.compareTo(right);
        }

        @Override
        public BigInteger zero() {
            return BigInteger.ZERO;
        }
    };

    private static final NumericAdapter<BigDecimal> BIG_DECIMAL_NUMERIC_ADAPTER = new NumericAdapter<BigDecimal>() {
        @Override
        public int compare(BigDecimal left, BigDecimal right) {
            return left.compareTo(right);
        }

        @Override
        public BigDecimal zero() {
            return BigDecimal.ZERO;
        }
    };

    private static final NumericAdapter<Float> FLOAT_NUMERIC_ADAPTER = new NumericAdapter<Float>() {
        @Override
        public int compare(Float left, Float right) {
            return left.floatValue() == right.floatValue() ? 0 : Float.compare(left, right);
        }

        @Override
        public Float zero() {
            return 0f;
        }

        @Override
        public boolean isNaN(Float value) {
            return value.isNaN();
        }
    };

    private static final NumericAdapter<Double> DOUBLE_NUMERIC_ADAPTER = new NumericAdapter<Double>() {
        @Override
        public int compare(Double left, Double right) {
            return left.doubleValue() == right.doubleValue() ? 0 : Double.compare(left, right);
        }

        @Override
        public Double zero() {
            return 0d;
        }

        @Override
        public boolean isNaN(Double value) {
            return value.isNaN();
        }
    };

    private static final TemporalAdapter<Instant> INSTANT_TEMPORAL_ADAPTER = new TemporalAdapter<Instant>() {
        @Override
        public boolean before(Instant value, Instant bound) {
            return value.isBefore(bound);
        }

        @Override
        public Instant current(Instant instant, ZoneId zone) {
            return instant;
        }
    };

    private static final TemporalAdapter<LocalDate> LOCAL_DATE_TEMPORAL_ADAPTER = new TemporalAdapter<LocalDate>() {
        @Override
        public boolean before(LocalDate value, LocalDate bound) {
            return value.isBefore(bound);
        }

        @Override
        public LocalDate current(Instant instant, ZoneId zone) {
            return instant.atZone(zone).toLocalDate();
        }
    };

    private static final TemporalAdapter<LocalDateTime> LOCAL_DATE_TIME_TEMPORAL_ADAPTER = new TemporalAdapter<LocalDateTime>() {
        @Override
        public boolean before(LocalDateTime value, LocalDateTime bound) {
            return value.isBefore(bound);
        }

        @Override
        public LocalDateTime current(Instant instant, ZoneId zone) {
            return LocalDateTime.ofInstant(instant, zone);
        }
    };

    private static final TemporalAdapter<OffsetDateTime> OFFSET_DATE_TIME_TEMPORAL_ADAPTER = new TemporalAdapter<OffsetDateTime>() {
        @Override
        public boolean before(OffsetDateTime value, OffsetDateTime bound) {
            return value.isBefore(bound);
        }

        @Override
        public OffsetDateTime current(Instant instant, ZoneId zone) {
            return OffsetDateTime.ofInstant(instant, zone);
        }
    };

    private static final TemporalAdapter<ZonedDateTime> ZONED_DATE_TIME_TEMPORAL_ADAPTER = new TemporalAdapter<ZonedDateTime>() {
        @Override
        public boolean before(ZonedDateTime value, ZonedDateTime bound) {
            return value.isBefore(bound);
        }

        @Override
        public ZonedDateTime current(Instant instant, ZoneId zone) {
            return ZonedDateTime.ofInstant(instant, zone);
        }
    };

    private final List<ValidationCondition<T>> conditions;

    private final Clock clock;

    private Validator(List<ValidationCondition<T>> conditions, Clock clock) {
        this.conditions = conditions;
        this.clock = clock;
    }

    public static <T> Validator.Builder<T> builder(Class<T> tClass) {
        Objects.requireNonNull(tClass);
        return new ObjectBuilderImpl<>();
    }

    private static String convertToNullIfBlank(String input) {
        return Optional.ofNullable(input).filter(value -> {
            for (int i = 0; i < value.length(); ++i) {
                if (!Character.isWhitespace(value.charAt(i))) {
                    return true;
                }
            }
            return false;
        }).orElse(null);
    }

    static void requireNonBlank(String input) {
        input = convertToNullIfBlank(input);
        Objects.requireNonNull(input);
    }

    private static void validateFieldName(String name) {
        String[] reservedCharacters = { "[", "]", "#", "." };
        for (String c : reservedCharacters) {
            if (name.contains(c)) {
                throw new IllegalArgumentException("Field name cannot have reserved characters");
            }
        }
    }

    private static <T> void registerCondition(
            AbstractNodeBuilder<T, ?> builder,
            ValidationConditionBuilder<T> conditionBuilder
    ) {
        builder.engine.register(conditionBuilder);
    }

    private static <T, B extends NodeBuilder<T, B>> B builtIn(
            NodeBuilder<T, B> node,
            String code,
            String message,
            Map<String, ?> attributes,
            Predicate<? super T> predicate
    ) {
        requireNonBlank(code);
        Objects.requireNonNull(message);
        Objects.requireNonNull(attributes);
        Objects.requireNonNull(predicate);
        Map<String, Object> params = Collections.unmodifiableMap(new HashMap<>(attributes));
        return node.custom((value, errors) -> {
            if (value == null || !predicate.test(value)) {
                errors.add(code, message, params);
            }
        });
    }

    private static ValidationError executionFailure(String path, RuntimeException failure) {
        return new ValidationError(
                path, DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED,
                failure.getClass().getName() + ": " + Try.to(failure::getMessage).orElse(null)
        );
    }

    private static <C, E> ContainerAdapter<C, E> indexed(ToIntFunction<C> length, BiFunction<C, Integer, E> element) {
        return new ContainerAdapter<C, E>() {
            @Override
            public int size(C value) {
                return length.applyAsInt(value);
            }

            @Override
            public Iterator<E> iterator(C value) {
                return new Iterator<E>() {
                    private int index;

                    @Override
                    public boolean hasNext() {
                        return index < length.applyAsInt(value);
                    }

                    @Override
                    public E next() {
                        if (!hasNext()) {
                            throw new NoSuchElementException();
                        }
                        return element.apply(value, index++);
                    }
                };
            }
        };
    }

    public List<ValidationError> validate(T instance) {
        return validate(instance, "#", new ValidationContext(clock.instant(), clock.getZone()));
    }

    private List<ValidationError> validate(T instance, String path, ValidationContext context) {
        ArrayList<ValidationError> validationErrors = new ArrayList<>();

        for (ValidationCondition<T> condition : conditions) {
            List<ValidationError> nodeValidationErrors = condition.validate(instance, path, context);
            validationErrors.addAll(nodeValidationErrors);
        }

        return Collections.unmodifiableList(validationErrors);
    }

    private enum RelativeTimeMode {
        PAST,
        PAST_OR_PRESENT,
        FUTURE,
        FUTURE_OR_PRESENT
    }

    @SuppressWarnings("unused")
    private interface ValidationConditionBuilder<T> {
        ValidationCondition<T> build();
    }

    @SuppressWarnings("unused")
    private interface ValidationCondition<T> {
        List<ValidationError> validate(T instance, String path, ValidationContext context);
    }

    public interface NodeBuilder<T, B extends NodeBuilder<T, B>> {
        B rule(Predicate<? super T> predicate);

        B rule(String code, Predicate<? super T> predicate);

        B rule(String code, String message, Predicate<? super T> predicate);

        B notNull();

        B notNull(String code);

        B notNull(String code, String message);

        B include(Validator<? super T> validator);

        B onlyIf(Predicate<? super T> predicate, Consumer<? super B> ruleConsumer);

        B custom(BiConsumer<? super T, ? super ErrorSink> callback);

        B anyOf(String code, Consumer<? super AnyOfOptions<T, B>> optionConsumer);

        B anyOf(Consumer<? super AnyOfOptions<T, B>> optionConsumer);

        B anyOf(String code, String message, Consumer<? super AnyOfOptions<T, B>> optionConsumer);

        B clock(Clock clock);

        Validator<T> build();
    }

    public interface FieldSelection<T, B extends FieldSelection<T, B>> extends NodeBuilder<T, B> {
        <R> B field(
                String name,
                Function<? super T, ? extends R> extractor,
                Consumer<? super Builder<R>> ruleConsumer
        );

        B stringField(
                String name,
                Function<? super T, ? extends String> extractor,
                Consumer<? super StringValidatorBuilder> ruleConsumer
        );

        B booleanField(
                String name,
                Function<? super T, ? extends Boolean> extractor,
                Consumer<? super BooleanValidatorBuilder> ruleConsumer
        );

        <C extends CharSequence> B charSequenceField(
                String name,
                Function<? super T, ? extends C> extractor,
                Consumer<? super CharSequenceValidatorBuilder<C>> ruleConsumer
        );

        B charField(
                String name,
                Function<? super T, ? extends Character> extractor,
                Consumer<? super CharacterValidatorBuilder> ruleConsumer
        );

        <E extends Enum<E>> B enumField(
                String name,
                Function<? super T, ? extends E> extractor,
                Consumer<? super EnumValidatorBuilder<E>> ruleConsumer
        );

        B intField(
                String name,
                Function<? super T, ? extends Integer> extractor,
                Consumer<? super NumericValidatorBuilder<Integer>> ruleConsumer
        );

        B byteField(
                String name,
                Function<? super T, ? extends Byte> extractor,
                Consumer<? super NumericValidatorBuilder<Byte>> ruleConsumer
        );

        B shortField(
                String name,
                Function<? super T, ? extends Short> extractor,
                Consumer<? super NumericValidatorBuilder<Short>> ruleConsumer
        );

        B longField(
                String name,
                Function<? super T, ? extends Long> extractor,
                Consumer<? super NumericValidatorBuilder<Long>> ruleConsumer
        );

        B bigIntegerField(
                String name,
                Function<? super T, ? extends BigInteger> extractor,
                Consumer<? super NumericValidatorBuilder<BigInteger>> ruleConsumer
        );

        B floatField(
                String name,
                Function<? super T, ? extends Float> extractor,
                Consumer<? super FloatingPointValidatorBuilder<Float>> ruleConsumer
        );

        B doubleField(
                String name,
                Function<? super T, ? extends Double> extractor,
                Consumer<? super FloatingPointValidatorBuilder<Double>> ruleConsumer
        );

        B decimalField(
                String name,
                Function<? super T, ? extends BigDecimal> extractor,
                Consumer<? super DecimalValidatorBuilder> ruleConsumer
        );

        B instantField(
                String name,
                Function<? super T, ? extends Instant> extractor,
                Consumer<? super TemporalValidatorBuilder<Instant>> ruleConsumer
        );

        B localDateField(
                String name,
                Function<? super T, ? extends LocalDate> extractor,
                Consumer<? super TemporalValidatorBuilder<LocalDate>> ruleConsumer
        );

        B localDateTimeField(
                String name,
                Function<? super T, ? extends LocalDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<LocalDateTime>> ruleConsumer
        );

        B offsetDateTimeField(
                String name,
                Function<? super T, ? extends OffsetDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<OffsetDateTime>> ruleConsumer
        );

        B zonedDateTimeField(
                String name,
                Function<? super T, ? extends ZonedDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<ZonedDateTime>> ruleConsumer
        );

        <E, C extends Iterable<? extends E>> B iterableField(
                String name,
                Function<? super T, ? extends C> extractor,
                Consumer<? super ContainerValidatorBuilder<C, E, Builder<E>>> ruleConsumer
        );

        <E> B arrayField(
                String name,
                Function<? super T, ? extends E[]> extractor,
                Consumer<? super ContainerValidatorBuilder<E[], E, Builder<E>>> ruleConsumer
        );

        <K, V, M extends Map<K, V>> B mapField(
                String name,
                Function<? super T, ? extends M> extractor,
                Consumer<? super ContainerValidatorBuilder<M, Map.Entry<K, V>, Builder<Map.Entry<K, V>>>> ruleConsumer
        );

        B booleanArrayField(
                String name,
                Function<? super T, ? extends boolean[]> extractor,
                Consumer<? super ContainerValidatorBuilder<boolean[], Boolean, BooleanValidatorBuilder>> ruleConsumer
        );

        B charArrayField(
                String name,
                Function<? super T, ? extends char[]> extractor,
                Consumer<? super ContainerValidatorBuilder<char[], Character, CharacterValidatorBuilder>> ruleConsumer
        );

        B byteArrayField(
                String name,
                Function<? super T, ? extends byte[]> extractor,
                Consumer<? super ContainerValidatorBuilder<byte[], Byte, NumericValidatorBuilder<Byte>>> ruleConsumer
        );

        B shortArrayField(
                String name,
                Function<? super T, ? extends short[]> extractor,
                Consumer<? super ContainerValidatorBuilder<short[], Short, NumericValidatorBuilder<Short>>> ruleConsumer
        );

        B intArrayField(
                String name,
                Function<? super T, ? extends int[]> extractor,
                Consumer<? super ContainerValidatorBuilder<int[], Integer, NumericValidatorBuilder<Integer>>> ruleConsumer
        );

        B longArrayField(
                String name,
                Function<? super T, ? extends long[]> extractor,
                Consumer<? super ContainerValidatorBuilder<long[], Long, NumericValidatorBuilder<Long>>> ruleConsumer
        );

        B floatArrayField(
                String name,
                Function<? super T, ? extends float[]> extractor,
                Consumer<? super ContainerValidatorBuilder<float[], Float, FloatingPointValidatorBuilder<Float>>> ruleConsumer
        );

        B doubleArrayField(
                String name,
                Function<? super T, ? extends double[]> extractor,
                Consumer<? super ContainerValidatorBuilder<double[], Double, FloatingPointValidatorBuilder<Double>>> ruleConsumer
        );

        <V> B optionalField(
                String name,
                Function<? super T, ? extends Optional<V>> extractor,
                Consumer<? super OptionalValidatorBuilder<Optional<V>, V, Builder<V>>> ruleConsumer
        );

        B optionalIntField(
                String name,
                Function<? super T, ? extends OptionalInt> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalInt, Integer, NumericValidatorBuilder<Integer>>> ruleConsumer
        );

        B optionalLongField(
                String name,
                Function<? super T, ? extends OptionalLong> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalLong, Long, NumericValidatorBuilder<Long>>> ruleConsumer
        );

        B optionalDoubleField(
                String name,
                Function<? super T, ? extends OptionalDouble> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalDouble, Double, FloatingPointValidatorBuilder<Double>>> ruleConsumer
        );
    }

    public interface TextRules<C extends CharSequence, B extends TextRules<C, B>> extends NodeBuilder<C, B> {
        default B notEmpty(String code, String message) {
            return rule(code, message, value -> value != null && value.length() > 0);
        }

        default B notEmpty(String code) {
            return notEmpty(code, DEFAULT_MESSAGE_MUST_NOT_BE_EMPTY);
        }

        default B notEmpty() {
            return notEmpty(CODE_NOT_EMPTY, DEFAULT_MESSAGE_MUST_NOT_BE_EMPTY);
        }

        default B notBlank() {
            return notBlank(
                    CODE_NOT_BLANK,
                    DEFAULT_MESSAGE_NOT_BLANK
            );
        }

        default B notBlank(String code) {
            return notBlank(code, DEFAULT_MESSAGE_NOT_BLANK);
        }

        default B notBlank(String code, String message) {
            return rule(code, message, value -> {
                if (value == null) {
                    return false;
                }

                for (int index = 0; index < value.length(); index++) {
                    if (!Character.isWhitespace(value.charAt(index))) {
                        return true;
                    }
                }

                return false;
            });
        }

        default B matches(String pattern) {
            return matches(
                    pattern,
                    CODE_MATCHES,
                    DEFAULT_MESSAGE_MATCHES + pattern
            );
        }

        default B matches(String pattern, String code) {
            return matches(
                    pattern,
                    code,
                    DEFAULT_MESSAGE_MATCHES + pattern
            );
        }

        default B matches(
                String pattern,
                String code,
                String message
        ) {
            Objects.requireNonNull(pattern);

            Pattern compiled = Pattern.compile(pattern);

            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("pattern", pattern),
                    value -> compiled.matcher(value).matches()
            );
        }
    }

    public interface LengthRules<C extends CharSequence, B extends LengthRules<C, B>>
            extends NodeBuilder<C, B> {

        default B minLength(int minimum) {
            return minLength(
                    minimum,
                    CODE_MIN_LENGTH,
                    DEFAULT_MESSAGE_MIN_LENGTH + minimum
            );
        }

        default B minLength(int minimum, String code) {
            return minLength(
                    minimum,
                    code,
                    DEFAULT_MESSAGE_MIN_LENGTH + minimum
            );
        }

        default B minLength(
                int minimum,
                String code,
                String message
        ) {
            if (minimum < 0) {
                throw new IllegalArgumentException(
                        "minimum must be non-negative"
                );
            }

            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("minLength", minimum),
                    value -> value.length() >= minimum
            );
        }

        default B maxLength(int maximum) {
            return maxLength(
                    maximum,
                    CODE_MAX_LENGTH,
                    DEFAULT_MESSAGE_MAX_LENGTH + maximum
            );
        }

        default B maxLength(int maximum, String code) {
            return maxLength(
                    maximum,
                    code,
                    DEFAULT_MESSAGE_MAX_LENGTH + maximum
            );
        }

        default B maxLength(
                int maximum,
                String code,
                String message
        ) {
            if (maximum < 0) {
                throw new IllegalArgumentException(
                        "maximum must be non-negative"
                );
            }

            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("maxLength", maximum),
                    value -> value.length() <= maximum
            );
        }
    }

    public interface BooleanRules<B extends BooleanRules<B>> extends NodeBuilder<Boolean, B> {
        default B isTrue(String code, String message) {
            return rule(code, message, Boolean.TRUE::equals);
        }

        default B isTrue() {
            return isTrue(CODE_IS_TRUE, DEFAULT_MESSAGE_IS_TRUE);
        }

        default B isTrue(String code) {
            return isTrue(code, DEFAULT_MESSAGE_IS_TRUE);
        }

        default B isFalse(String code, String message) {
            return rule(code, message, Boolean.FALSE::equals);
        }

        default B isFalse() {
            return isFalse(CODE_IS_FALSE, DEFAULT_MESSAGE_IS_FALSE);
        }

        default B isFalse(String code) {
            return isFalse(code, DEFAULT_MESSAGE_IS_FALSE);
        }
    }

    public interface CharRules<B extends CharRules<B>> extends NodeBuilder<Character, B> {
        default B isLetter(String code, String message) {
            return rule(code, message, v -> v != null && Character.isLetter(v));
        }

        default B isLetter() {
            return isLetter(CODE_IS_LETTER, DEFAULT_MESSAGE_MUST_BE_A_LETTER);
        }

        default B isLetter(String code) {
            return isLetter(code, DEFAULT_MESSAGE_MUST_BE_A_LETTER);
        }

        default B isDigit() {
            return isDigit(CODE_IS_DIGIT, DEFAULT_MESSAGE_MUST_BE_A_DIGIT);
        }

        default B isDigit(String code) {
            return isDigit(code, DEFAULT_MESSAGE_MUST_BE_A_DIGIT);
        }

        default B isDigit(String code, String message) {
            return rule(code, message, value -> value != null && Character.isDigit(value));
        }
    }

    public interface AllowedValuesRules<T, B extends AllowedValuesRules<T, B>> extends NodeBuilder<T, B> {
        default B oneOf(Collection<? extends T> values) {
            return oneOf(values, "oneOf", "Must be an allowed value");
        }

        default B oneOf(Collection<? extends T> values, String code) {
            return oneOf(values, code, "Must be an allowed value");
        }

        default B oneOf(Collection<? extends T> values, String code, String message) {
            requireNonBlank(code);
            Objects.requireNonNull(message);
            Objects.requireNonNull(values);
            Set<T> allowed = Collections.unmodifiableSet(new HashSet<>(values));
            return custom((value, errors) -> {
                if (!allowed.contains(value)) {
                    errors.add(code, message, Collections.singletonMap("allowedValues", allowed));
                }
            });
        }
    }

    public interface ForbiddenValuesRules<T, B extends ForbiddenValuesRules<T, B>> extends NodeBuilder<T, B> {
        default B noneOf(Collection<? extends T> values) {
            return noneOf(values, "noneOf", "Must not be a forbidden value");
        }

        default B noneOf(Collection<? extends T> values, String code) {
            return noneOf(values, code, "Must not be a forbidden value");
        }

        default B noneOf(Collection<? extends T> values, String code, String message) {
            requireNonBlank(code);
            Objects.requireNonNull(message);
            Objects.requireNonNull(values);
            Set<T> forbidden = Collections.unmodifiableSet(new HashSet<>(values));
            return custom((value, errors) -> {
                if (forbidden.contains(value)) {
                    errors.add(code, message, Collections.singletonMap("forbiddenValues", forbidden));
                }
            });
        }
    }

    public interface NumericRules<N extends Number, B extends NumericRules<N, B>> extends NodeBuilder<N, B> {
        default B min(N bound) {
            return min(bound, CODE_MIN, DEFAULT_MESSAGE_MUST_BE_AT_LEAST + " " + bound);
        }

        default B min(N bound, String code) {
            return min(bound, code, DEFAULT_MESSAGE_MUST_BE_AT_LEAST + " " + bound);
        }

        B min(N bound, String code, String message);

        default B max(N bound) {
            return max(bound, CODE_MAX, "Must be at most " + bound);
        }

        default B max(N bound, String code) {
            return max(bound, code, "Must be at most " + bound);
        }

        B max(N bound, String code, String message);

        default B between(N minimum, N maximum) {
            return between(minimum, maximum, CODE_BETWEEN, "Must be between " + minimum + " and " + maximum);
        }

        default B between(N minimum, N maximum, String code) {
            return between(minimum, maximum, code, "Must be between " + minimum + " and " + maximum);
        }

        B between(N minimum, N maximum, String code, String message);

        default B positive() {
            return positive(CODE_POSITIVE, DEFAULT_MESSAGE_MUST_BE_POSITIVE);
        }

        default B positive(String code) {
            return positive(code, DEFAULT_MESSAGE_MUST_BE_POSITIVE);
        }

        B positive(String code, String message);

        default B positiveOrZero() {
            return positiveOrZero(CODE_POSITIVE_OR_ZERO, DEFAULT_MESSAGE_MUST_BE_POSITIVE_OR_ZERO);
        }

        default B positiveOrZero(String code) {
            return positiveOrZero(code, DEFAULT_MESSAGE_MUST_BE_POSITIVE_OR_ZERO);
        }

        B positiveOrZero(String code, String message);

        default B negative() {
            return negative(CODE_NEGATIVE, DEFAULT_MESSAGE_MUST_BE_NEGATIVE);
        }

        default B negative(String code) {
            return negative(code, DEFAULT_MESSAGE_MUST_BE_NEGATIVE);
        }

        B negative(String code, String message);

        default B negativeOrZero() {
            return negativeOrZero(CODE_NEGATIVE_OR_ZERO, DEFAULT_MESSAGE_MUST_BE_NEGATIVE_OR_ZERO);
        }

        default B negativeOrZero(String code) {
            return negativeOrZero(code, DEFAULT_MESSAGE_MUST_BE_NEGATIVE_OR_ZERO);
        }

        B negativeOrZero(String code, String message);
    }

    public interface DecimalDigitsRules<B extends DecimalDigitsRules<B>> extends NodeBuilder<BigDecimal, B> {
        default B digits(int integerPlaces, int fractionPlaces) {
            return digits(integerPlaces, fractionPlaces, CODE_DIGITS, DEFAULT_MESSAGE_TOO_MANY_DECIMAL_DIGITS);
        }

        default B digits(int integerPlaces, int fractionPlaces, String code) {
            return digits(integerPlaces, fractionPlaces, code, DEFAULT_MESSAGE_TOO_MANY_DECIMAL_DIGITS);
        }

        default B digits(int integerPlaces, int fractionPlaces, String code, String message) {
            if (integerPlaces < 0 || fractionPlaces < 0)
                throw new IllegalArgumentException("Digit limits must be non-negative");
            Map<String, Object> attributes = new HashMap<>();
            attributes.put("integerPlaces", integerPlaces);
            attributes.put("fractionPlaces", fractionPlaces);
            return builtIn(
                    this,
                    code,
                    message,
                    attributes,
                    value -> Math.max(0L, (long) value.precision() - value.scale()) <= integerPlaces
                            && Math.max(0, value.scale()) <= fractionPlaces
            );
        }
    }

    public interface FiniteRules<N extends Number, B extends FiniteRules<N, B>> extends NodeBuilder<N, B> {
        default B finite() {
            return finite(CODE_FINITE, DEFAULT_MESSAGE_MUST_BE_FINITE);
        }

        default B finite(String code) {
            return finite(code, DEFAULT_MESSAGE_MUST_BE_FINITE);
        }

        B finite(String code, String message);
    }

    public interface TemporalRules<T extends TemporalAccessor, B extends TemporalRules<T, B>>
            extends NodeBuilder<T, B> {
        default B before(T bound) {
            return before(bound, CODE_BEFORE, DEFAULT_MESSAGE_MUST_BE_BEFORE + " " + bound);
        }

        default B before(T bound, String code) {
            return before(bound, code, DEFAULT_MESSAGE_MUST_BE_BEFORE + " " + bound);
        }

        B before(T bound, String code, String message);

        default B after(T bound) {
            return after(bound, CODE_AFTER, "Must be after " + bound);
        }

        default B after(T bound, String code) {
            return after(bound, code, "Must be after " + bound);
        }

        B after(T bound, String code, String message);

        default B past() {
            return past(CODE_PAST, "Must be in the past");
        }

        default B past(String code) {
            return past(code, "Must be in the past");
        }

        B past(String code, String message);

        default B pastOrPresent() {
            return pastOrPresent(CODE_PAST_OR_PRESENT, "Must be in the past or present");
        }

        default B pastOrPresent(String code) {
            return pastOrPresent(code, "Must be in the past or present");
        }

        B pastOrPresent(String code, String message);

        default B future() {
            return future(CODE_FUTURE, "Must be in the future");
        }

        default B future(String code) {
            return future(code, "Must be in the future");
        }

        B future(String code, String message);

        default B futureOrPresent() {
            return futureOrPresent(CODE_FUTURE_OR_PRESENT, "Must be in the future or present");
        }

        default B futureOrPresent(String code) {
            return futureOrPresent(code, "Must be in the future or present");
        }

        B futureOrPresent(String code, String message);
    }

    public interface ContainerSizeRules<C, B extends ContainerSizeRules<C, B>> extends NodeBuilder<C, B> {
        default B notEmpty() {
            return notEmpty(Validator.CODE_NOT_EMPTY, DEFAULT_MESSAGE_MUST_NOT_BE_EMPTY);
        }

        default B notEmpty(String code) {
            return notEmpty(code, DEFAULT_MESSAGE_MUST_NOT_BE_EMPTY);
        }

        B notEmpty(String code, String message);

        default B minSize(int bound) {
            return minSize(bound, CODE_MIN_SIZE, "Size must be at least " + bound);
        }

        default B minSize(int bound, String code) {
            return minSize(bound, code, "Size must be at least " + bound);
        }

        B minSize(int bound, String code, String message);

        default B maxSize(int bound) {
            return maxSize(bound, CODE_MAX_SIZE, "Size must be at most " + bound);
        }

        default B maxSize(int bound, String code) {
            return maxSize(bound, code, "Size must be at most " + bound);
        }

        B maxSize(int bound, String code, String message);
    }

    public interface EachRules<C, E, EB extends NodeBuilder<E, EB>, B extends EachRules<C, E, EB, B>>
            extends NodeBuilder<C, B> {
        B validateEach(Consumer<? super EB> ruleConsumer);
    }

    public interface OptionalRules<O, V, VB extends NodeBuilder<V, VB>, B extends OptionalRules<O, V, VB, B>>
            extends NodeBuilder<O, B> {
        default B isPresent() {
            return isPresent("isPresent", "Must be present");
        }

        default B isPresent(String code) {
            return isPresent(code, "Must be present");
        }

        B isPresent(String code, String message);

        B presentValue(Consumer<? super VB> rules);
    }

    public interface Builder<T> extends FieldSelection<T, Builder<T>> {
    }

    public interface StringValidatorBuilder
            extends TextRules<String, StringValidatorBuilder>, LengthRules<String, StringValidatorBuilder> {
    }

    public interface CharSequenceValidatorBuilder<C extends CharSequence>
            extends TextRules<C, CharSequenceValidatorBuilder<C>>, LengthRules<C, CharSequenceValidatorBuilder<C>> {
    }

    public interface BooleanValidatorBuilder extends BooleanRules<BooleanValidatorBuilder> {
    }

    public interface CharacterValidatorBuilder
            extends CharRules<CharacterValidatorBuilder>, AllowedValuesRules<Character, CharacterValidatorBuilder> {
    }

    public interface EnumValidatorBuilder<E extends Enum<E>>
            extends AllowedValuesRules<E, EnumValidatorBuilder<E>>, ForbiddenValuesRules<E, EnumValidatorBuilder<E>> {
    }

    public interface NumericValidatorBuilder<N extends Number> extends NumericRules<N, NumericValidatorBuilder<N>> {
    }

    public interface FloatingPointValidatorBuilder<N extends Number> extends
            NumericRules<N, FloatingPointValidatorBuilder<N>>, FiniteRules<N, FloatingPointValidatorBuilder<N>> {
    }

    public interface DecimalValidatorBuilder
            extends NumericRules<BigDecimal, DecimalValidatorBuilder>, DecimalDigitsRules<DecimalValidatorBuilder> {
    }

    public interface TemporalValidatorBuilder<T extends TemporalAccessor>
            extends TemporalRules<T, TemporalValidatorBuilder<T>> {
    }

    public interface ContainerValidatorBuilder<C, E, EB extends NodeBuilder<E, EB>>
            extends ContainerSizeRules<C, ContainerValidatorBuilder<C, E, EB>>,
            EachRules<C, E, EB, ContainerValidatorBuilder<C, E, EB>> {
    }

    public interface OptionalValidatorBuilder<O, V, VB extends NodeBuilder<V, VB>>
            extends OptionalRules<O, V, VB, OptionalValidatorBuilder<O, V, VB>> {
    }

    private interface NumericAdapter<N> {
        int compare(N left, N right);

        N zero();

        default boolean isNaN(N value) {
            return false;
        }

        default void requireBound(N bound) {
            Objects.requireNonNull(bound);
            if (isNaN(bound))
                throw new IllegalArgumentException("NaN is not a valid bound");
        }

        default boolean atLeast(N value, N bound) {
            return !isNaN(value) && compare(value, bound) >= 0;
        }

        default boolean atMost(N value, N bound) {
            return !isNaN(value) && compare(value, bound) <= 0;
        }
    }

    private interface TemporalAdapter<T> {
        boolean before(T value, T bound);

        T current(Instant instant, ZoneId zone);
    }

    private interface ContainerAdapter<C, E> {
        int size(C value);

        Iterator<? extends E> iterator(C value);
    }

    private interface OptionalAdapter<O, V> {
        boolean present(O optional);

        V value(O optional);
    }

    private static final class BuilderEngine<T> {
        private final List<ValidationConditionBuilder<T>> conditionBuilders = new ArrayList<>();

        private Clock clock = Clock.systemDefaultZone();

        private void register(ValidationConditionBuilder<T> conditionBuilder) {
            conditionBuilders.add(Objects.requireNonNull(conditionBuilder));
        }

        private Validator<T> build() {
            List<ValidationCondition<T>> conditions = conditionBuilders.stream()
                    .map(ValidationConditionBuilder::build)
                    .collect(Collectors.toList());
            return new Validator<>(conditions, clock);
        }
    }

    static abstract class AbstractNodeBuilder<T, B extends NodeBuilder<T, B>> implements NodeBuilder<T, B> {
        private final BuilderEngine<T> engine = new BuilderEngine<>();

        protected abstract B self();

        protected abstract B newScope();

        @Override
        public final B rule(String code, String message, Predicate<? super T> predicate) {
            CurrentNodeValidationCondition<T> currentNodeValidationCondition = new CurrentNodeValidationCondition<>(
                    code, message, predicate
            );
            engine.register(currentNodeValidationCondition);
            return self();
        }

        @Override
        public final B rule(Predicate<? super T> predicate) {
            return rule(
                    DEFAULT_CODE_RULE_UNSATISFIED,
                    DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED,
                    predicate
            );
        }

        @Override
        public final B rule(String code, Predicate<? super T> predicate) {
            return rule(code, DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED, predicate);
        }

        @Override
        public final B notNull(String code, String message) {
            return this.rule(code, message, Objects::nonNull);
        }

        @Override
        public final B notNull() {
            return notNull(CODE_NOT_NULL, DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED);
        }

        @Override
        public final B notNull(String code) {
            return notNull(code, DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED);
        }

        @Override
        public final B include(Validator<? super T> validator) {
            engine.register(new IncludedValidatorValidationCondition<>(validator));
            return self();
        }

        @Override
        public final B custom(BiConsumer<? super T, ? super ErrorSink> callback) {
            CustomValidationCondition<T> validationCondition = new CustomValidationCondition<>(callback);
            engine.register(validationCondition);
            return self();
        }

        @Override
        public final B onlyIf(Predicate<? super T> predicate, Consumer<? super B> ruleConsumer) {
            Objects.requireNonNull(predicate);
            Objects.requireNonNull(ruleConsumer);

            B child = newScope();
            ruleConsumer.accept(child);

            engine.register(new ConditionalValidationConditionBuilder<>(predicate, child));
            return self();
        }

        @Override
        public final B anyOf(String code, Consumer<? super AnyOfOptions<T, B>> optionConsumer) {
            return anyOf(code, DEFAULT_MESSAGE_ANY_OF_NOT_SATISFIED, optionConsumer);
        }

        @Override
        public final B anyOf(Consumer<? super AnyOfOptions<T, B>> optionConsumer) {
            return anyOf(DEFAULT_CODE_ANY_OF_UNSATISFIED, DEFAULT_MESSAGE_ANY_OF_NOT_SATISFIED, optionConsumer);
        }

        @Override
        public final B anyOf(String code, String message, Consumer<? super AnyOfOptions<T, B>> optionConsumer) {
            Objects.requireNonNull(optionConsumer);

            AnyOfOptions<T, B> anyOfOptions = new AnyOfOptions<>(this::newScope);
            optionConsumer.accept(anyOfOptions);
            AnyOfValidationConditionBuilder<T, B> conditionBuilder = new AnyOfValidationConditionBuilder<>(
                    code, message, anyOfOptions
            );
            engine.register(conditionBuilder);
            return self();
        }

        @Override
        public final B clock(Clock clock) {
            engine.clock = Objects.requireNonNull(clock);
            return self();
        }

        @Override
        public final Validator<T> build() {
            return engine.build();
        }
    }

    private static final class ObjectBuilderImpl<T> extends AbstractNodeBuilder<T, Builder<T>> implements Builder<T> {

        @Override
        protected Builder<T> self() {
            return this;
        }

        @Override
        protected Builder<T> newScope() {
            return BuilderFactories.objectBuilder();
        }

        @Override
        public <R> Builder<T> field(
                String name,
                Function<? super T, ? extends R> extractor,
                Consumer<? super Builder<R>> ruleConsumer
        ) {
            requireNonBlank(name);
            validateFieldName(name);
            Objects.requireNonNull(extractor);
            Objects.requireNonNull(ruleConsumer);

            Builder<R> child = BuilderFactories.objectBuilder();
            ruleConsumer.accept(child);

            FieldValidationConditionBuilder<T, R> validationCondition = new FieldValidationConditionBuilder<>(
                    name, extractor, child
            );
            registerCondition(this, validationCondition);
            return self();
        }

        @Override
        public Builder<T> stringField(
                String name,
                Function<? super T, ? extends String> extractor,
                Consumer<? super StringValidatorBuilder> ruleConsumer
        ) {
            return selectField(name, extractor, BuilderFactories::stringBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> booleanField(
                String name,
                Function<? super T, ? extends Boolean> extractor,
                Consumer<? super BooleanValidatorBuilder> ruleConsumer
        ) {
            return selectField(name, extractor, BuilderFactories::booleanBuilder, ruleConsumer);
        }

        @Override
        public <C extends CharSequence> Builder<T> charSequenceField(
                String name,
                Function<? super T, ? extends C> extractor,
                Consumer<? super CharSequenceValidatorBuilder<C>> ruleConsumer
        ) {
            Supplier<CharSequenceValidatorBuilder<C>> charSequenceBuilder = BuilderFactories::charSequenceBuilder;
            return selectField(name, extractor, charSequenceBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> charField(
                String name,
                Function<? super T, ? extends Character> extractor,
                Consumer<? super CharacterValidatorBuilder> ruleConsumer
        ) {
            return selectField(name, extractor, BuilderFactories::characterBuilder, ruleConsumer);
        }

        @Override
        public <E extends Enum<E>> Builder<T> enumField(
                String name,
                Function<? super T, ? extends E> extractor,
                Consumer<? super EnumValidatorBuilder<E>> ruleConsumer
        ) {
            Supplier<EnumValidatorBuilder<E>> enumBuilder = BuilderFactories::enumBuilder;
            return selectField(name, extractor, enumBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> intField(
                String name,
                Function<? super T, ? extends Integer> extractor,
                Consumer<? super NumericValidatorBuilder<Integer>> ruleConsumer
        ) {
            Supplier<NumericValidatorBuilder<Integer>> numericValidatorBuilder = () -> BuilderFactories
                    .numericBuilder(INTEGER_NUMERIC_ADAPTER);
            return selectField(name, extractor, numericValidatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> byteField(
                String name,
                Function<? super T, ? extends Byte> extractor,
                Consumer<? super NumericValidatorBuilder<Byte>> ruleConsumer
        ) {
            Supplier<NumericValidatorBuilder<Byte>> numericValidatorBuilder = () -> BuilderFactories
                    .numericBuilder(BYTE_NUMERIC_ADAPTER);
            return selectField(name, extractor, numericValidatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> shortField(
                String name,
                Function<? super T, ? extends Short> extractor,
                Consumer<? super NumericValidatorBuilder<Short>> ruleConsumer
        ) {
            Supplier<NumericValidatorBuilder<Short>> numericValidatorBuilder = () -> BuilderFactories
                    .numericBuilder(SHORT_NUMERIC_ADAPTER);
            return selectField(name, extractor, numericValidatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> longField(
                String name,
                Function<? super T, ? extends Long> extractor,
                Consumer<? super NumericValidatorBuilder<Long>> ruleConsumer
        ) {
            Supplier<NumericValidatorBuilder<Long>> numericValidatorBuilder = () -> BuilderFactories
                    .numericBuilder(LONG_NUMERIC_ADAPTER);
            return selectField(name, extractor, numericValidatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> bigIntegerField(
                String name,
                Function<? super T, ? extends BigInteger> extractor,
                Consumer<? super NumericValidatorBuilder<BigInteger>> ruleConsumer
        ) {
            Supplier<NumericValidatorBuilder<BigInteger>> numericValidatorBuilder = () -> BuilderFactories
                    .numericBuilder(BIG_INTEGER_NUMERIC_ADAPTER);
            return selectField(name, extractor, numericValidatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> floatField(
                String name,
                Function<? super T, ? extends Float> extractor,
                Consumer<? super FloatingPointValidatorBuilder<Float>> ruleConsumer
        ) {
            Supplier<FloatingPointValidatorBuilder<Float>> validatorBuilder = () -> BuilderFactories
                    .floatingPointBuilder(FLOAT_NUMERIC_ADAPTER, Float::isFinite);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> doubleField(
                String name,
                Function<? super T, ? extends Double> extractor,
                Consumer<? super FloatingPointValidatorBuilder<Double>> ruleConsumer
        ) {
            Supplier<FloatingPointValidatorBuilder<Double>> validatorBuilder = () -> BuilderFactories
                    .floatingPointBuilder(DOUBLE_NUMERIC_ADAPTER, Double::isFinite);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> decimalField(
                String name,
                Function<? super T, ? extends BigDecimal> extractor,
                Consumer<? super DecimalValidatorBuilder> ruleConsumer
        ) {
            Supplier<DecimalValidatorBuilder> validatorBuilder = BuilderFactories::decimalBuilder;
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> instantField(
                String name,
                Function<? super T, ? extends Instant> extractor,
                Consumer<? super TemporalValidatorBuilder<Instant>> ruleConsumer
        ) {
            Supplier<TemporalValidatorBuilder<Instant>> validatorBuilder = () -> BuilderFactories
                    .temporalBuilder(INSTANT_TEMPORAL_ADAPTER);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> localDateField(
                String name,
                Function<? super T, ? extends LocalDate> extractor,
                Consumer<? super TemporalValidatorBuilder<LocalDate>> ruleConsumer
        ) {
            Supplier<TemporalValidatorBuilder<LocalDate>> validatorBuilder = () -> BuilderFactories
                    .temporalBuilder(LOCAL_DATE_TEMPORAL_ADAPTER);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> localDateTimeField(
                String name,
                Function<? super T, ? extends LocalDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<LocalDateTime>> ruleConsumer
        ) {
            Supplier<TemporalValidatorBuilder<LocalDateTime>> validatorBuilder = () -> BuilderFactories
                    .temporalBuilder(LOCAL_DATE_TIME_TEMPORAL_ADAPTER);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> offsetDateTimeField(
                String name,
                Function<? super T, ? extends OffsetDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<OffsetDateTime>> ruleConsumer
        ) {
            Supplier<TemporalValidatorBuilder<OffsetDateTime>> validatorBuilder = () -> BuilderFactories
                    .temporalBuilder(OFFSET_DATE_TIME_TEMPORAL_ADAPTER);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public Builder<T> zonedDateTimeField(
                String name,
                Function<? super T, ? extends ZonedDateTime> extractor,
                Consumer<? super TemporalValidatorBuilder<ZonedDateTime>> ruleConsumer
        ) {
            Supplier<TemporalValidatorBuilder<ZonedDateTime>> validatorBuilder = () -> BuilderFactories
                    .temporalBuilder(ZONED_DATE_TIME_TEMPORAL_ADAPTER);
            return selectField(name, extractor, validatorBuilder, ruleConsumer);
        }

        @Override
        public <E, C extends Iterable<? extends E>> Builder<T> iterableField(
                String name,
                Function<? super T, ? extends C> extractor,
                Consumer<? super ContainerValidatorBuilder<C, E, Builder<E>>> ruleConsumer
        ) {
            Supplier<ContainerValidatorBuilder<C, E, Builder<E>>> validatorBuilder = BuilderFactories::iterableBuilder;
            return this.selectField(
                    name,
                    extractor,
                    validatorBuilder,
                    ruleConsumer
            );
        }

        @Override
        public <E> Builder<T> arrayField(
                String name,
                Function<? super T, ? extends E[]> extractor,
                Consumer<? super ContainerValidatorBuilder<E[], E, Builder<E>>> ruleConsumer
        ) {
            Supplier<ContainerValidatorBuilder<E[], E, Builder<E>>> validatorBuilder = BuilderFactories::arrayBuilder;
            return this.selectField(
                    name,
                    extractor,
                    validatorBuilder,
                    ruleConsumer
            );
        }

        @Override
        public <K, V, M extends Map<K, V>> Builder<T> mapField(
                String name,
                Function<? super T, ? extends M> extractor,
                Consumer<? super ContainerValidatorBuilder<M, Map.Entry<K, V>, Builder<Map.Entry<K, V>>>> ruleConsumer
        ) {
            Supplier<ContainerValidatorBuilder<M, Map.Entry<K, V>, Builder<Map.Entry<K, V>>>> validatorBuilder = BuilderFactories::mapBuilder;
            return this.selectField(
                    name,
                    extractor,
                    validatorBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> booleanArrayField(
                String name,
                Function<? super T, ? extends boolean[]> extractor,
                Consumer<? super ContainerValidatorBuilder<boolean[], Boolean, BooleanValidatorBuilder>> ruleConsumer
        ) {
            Supplier<ContainerValidatorBuilder<boolean[], Boolean, BooleanValidatorBuilder>> validatorBuilder = BuilderFactories::booleanArrayBuilder;
            return this.selectField(
                    name,
                    extractor,
                    validatorBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> charArrayField(
                String name,
                Function<? super T, ? extends char[]> extractor,
                Consumer<? super ContainerValidatorBuilder<char[], Character, CharacterValidatorBuilder>> ruleConsumer
        ) {
            return this.selectField(
                    name,
                    extractor,
                    BuilderFactories::charArrayBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> byteArrayField(
                String name,
                Function<? super T, ? extends byte[]> extractor,
                Consumer<? super ContainerValidatorBuilder<byte[], Byte, NumericValidatorBuilder<Byte>>> ruleConsumer
        ) {
            return this.selectField(
                    name,
                    extractor,
                    BuilderFactories::byteArrayBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> shortArrayField(
                String name,
                Function<? super T, ? extends short[]> extractor,
                Consumer<? super ContainerValidatorBuilder<short[], Short, NumericValidatorBuilder<Short>>> ruleConsumer
        ) {
            return this.selectField(
                    name,
                    extractor,
                    BuilderFactories::shortArrayBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> intArrayField(
                String name,
                Function<? super T, ? extends int[]> extractor,
                Consumer<? super ContainerValidatorBuilder<int[], Integer, NumericValidatorBuilder<Integer>>> ruleConsumer
        ) {
            return this.selectField(
                    name,
                    extractor,
                    BuilderFactories::intArrayBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> longArrayField(
                String name,
                Function<? super T, ? extends long[]> extractor,
                Consumer<? super ContainerValidatorBuilder<long[], Long, NumericValidatorBuilder<Long>>> ruleConsumer
        ) {
            return this.selectField(
                    name,
                    extractor,
                    BuilderFactories::longArrayBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> floatArrayField(
                String name,
                Function<? super T, ? extends float[]> extractor,
                Consumer<? super ContainerValidatorBuilder<float[], Float, FloatingPointValidatorBuilder<Float>>> ruleConsumer
        ) {
            return this
                    .selectField(
                            name,
                            extractor,
                            BuilderFactories::floatArrayBuilder,
                            ruleConsumer
                    );
        }

        @Override
        public Builder<T> doubleArrayField(
                String name,
                Function<? super T, ? extends double[]> extractor,
                Consumer<? super ContainerValidatorBuilder<double[], Double, FloatingPointValidatorBuilder<Double>>> ruleConsumer
        ) {
            return this
                    .selectField(
                            name,
                            extractor,
                            BuilderFactories::doubleArrayBuilder,
                            ruleConsumer
                    );
        }

        @Override
        public <V> Builder<T> optionalField(
                String name,
                Function<? super T, ? extends Optional<V>> extractor,
                Consumer<? super OptionalValidatorBuilder<Optional<V>, V, Builder<V>>> ruleConsumer
        ) {
            Supplier<OptionalValidatorBuilder<Optional<V>, V, Builder<V>>> validatorBuilder = BuilderFactories::optionalBuilder;
            return this.selectField(
                    name,
                    extractor,
                    validatorBuilder,
                    ruleConsumer
            );
        }

        @Override
        public Builder<T> optionalIntField(
                String name,
                Function<? super T, ? extends OptionalInt> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalInt, Integer, NumericValidatorBuilder<Integer>>> ruleConsumer
        ) {
            return this
                    .selectField(
                            name,
                            extractor,
                            BuilderFactories::optionalIntBuilder,
                            ruleConsumer
                    );
        }

        @Override
        public Builder<T> optionalLongField(
                String name,
                Function<? super T, ? extends OptionalLong> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalLong, Long, NumericValidatorBuilder<Long>>> ruleConsumer
        ) {
            return this
                    .selectField(
                            name,
                            extractor,
                            BuilderFactories::optionalLongBuilder,
                            ruleConsumer
                    );
        }

        @Override
        public Builder<T> optionalDoubleField(
                String name,
                Function<? super T, ? extends OptionalDouble> extractor,
                Consumer<? super OptionalValidatorBuilder<OptionalDouble, Double, FloatingPointValidatorBuilder<Double>>> ruleConsumer
        ) {
            return this
                    .selectField(
                            name,
                            extractor,
                            BuilderFactories::optionalDoubleBuilder,
                            ruleConsumer
                    );
        }

        private <V, FB extends NodeBuilder<V, FB>> Builder<T> selectField(
                String name,
                Function<? super T, ? extends V> extractor,
                Supplier<? extends FB> factory,
                Consumer<? super FB> ruleConsumer
        ) {
            requireNonBlank(name);
            validateFieldName(name);
            Objects.requireNonNull(extractor);
            Objects.requireNonNull(factory);
            Objects.requireNonNull(ruleConsumer);

            FB child = Objects.requireNonNull(factory.get());
            ruleConsumer.accept(child);

            registerCondition(
                    this,
                    new FieldValidationConditionBuilder<>(
                            name, extractor, child
                    )
            );

            return self();
        }

    }

    private static final class StringBuilderImpl extends AbstractNodeBuilder<String, StringValidatorBuilder>
            implements StringValidatorBuilder {

        @Override
        protected StringValidatorBuilder self() {
            return this;
        }

        @Override
        protected StringValidatorBuilder newScope() {
            return BuilderFactories.stringBuilder();
        }
    }

    private static final class CharSequenceBuilderImpl<C extends CharSequence>
            extends AbstractNodeBuilder<C, CharSequenceValidatorBuilder<C>> implements CharSequenceValidatorBuilder<C> {

        @Override
        protected CharSequenceValidatorBuilder<C> self() {
            return this;
        }

        @Override
        protected CharSequenceValidatorBuilder<C> newScope() {
            return BuilderFactories.charSequenceBuilder();
        }
    }

    private static final class BooleanBuilderImpl extends AbstractNodeBuilder<Boolean, BooleanValidatorBuilder>
            implements BooleanValidatorBuilder {

        @Override
        protected BooleanValidatorBuilder self() {
            return this;
        }

        @Override
        protected BooleanValidatorBuilder newScope() {
            return BuilderFactories.booleanBuilder();
        }
    }

    private static final class CharacterBuilderImpl extends AbstractNodeBuilder<Character, CharacterValidatorBuilder>
            implements CharacterValidatorBuilder {

        @Override
        protected CharacterValidatorBuilder self() {
            return this;
        }

        @Override
        protected CharacterValidatorBuilder newScope() {
            return BuilderFactories.characterBuilder();
        }
    }

    private static final class EnumBuilderImpl<E extends Enum<E>>
            extends AbstractNodeBuilder<E, EnumValidatorBuilder<E>> implements EnumValidatorBuilder<E> {

        @Override
        protected EnumValidatorBuilder<E> self() {
            return this;
        }

        @Override
        protected EnumValidatorBuilder<E> newScope() {
            return BuilderFactories.enumBuilder();
        }
    }

    private static abstract class AbstractNumericBuilder<N extends Number, B extends NumericRules<N, B>>
            extends AbstractNodeBuilder<N, B> implements NumericRules<N, B> {
        protected final NumericAdapter<N> adapter;

        private AbstractNumericBuilder(NumericAdapter<N> adapter) {
            this.adapter = Objects.requireNonNull(adapter);
        }

        @Override
        public final B min(N bound, String code, String message) {
            NumericAdapter<N> numericAdapter = this.adapter;
            numericAdapter.requireBound(bound);
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("min", bound),
                    value -> numericAdapter.atLeast(value, bound)
            );
        }

        @Override
        public B max(N bound, String code, String message) {
            NumericAdapter<N> numericAdapter = this.adapter;
            numericAdapter.requireBound(bound);
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("max", bound),
                    value -> numericAdapter.atMost(value, bound)
            );
        }

        @Override
        public B between(N minimum, N maximum, String code, String message) {
            NumericAdapter<N> comparison = adapter;
            comparison.requireBound(minimum);
            comparison.requireBound(maximum);
            if (comparison.compare(minimum, maximum) > 0)
                throw new IllegalArgumentException("Minimum exceeds maximum");
            Map<String, Object> attributes = new HashMap<>();
            attributes.put("min", minimum);
            attributes.put("max", maximum);
            return builtIn(
                    this,
                    code,
                    message,
                    attributes,
                    value -> comparison.atLeast(value, minimum) && comparison.atMost(value, maximum)
            );
        }

        @Override
        public B positive(String code, String message) {
            NumericAdapter<N> comparison = adapter;
            N zero = comparison.zero();
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.emptyMap(),
                    value -> !comparison.isNaN(value) && comparison.compare(value, zero) > 0
            );
        }

        @Override
        public B positiveOrZero(String code, String message) {
            NumericAdapter<N> comparison = adapter;
            N zero = comparison.zero();
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.emptyMap(),
                    value -> !comparison.isNaN(value) && comparison.compare(value, zero) >= 0
            );
        }

        @Override
        public B negative(String code, String message) {
            NumericAdapter<N> comparison = adapter;
            N zero = comparison.zero();
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.emptyMap(),
                    value -> !comparison.isNaN(value) && comparison.compare(value, zero) < 0
            );
        }

        @Override
        public B negativeOrZero(String code, String message) {
            NumericAdapter<N> comparison = adapter;
            N zero = comparison.zero();
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.emptyMap(),
                    value -> !comparison.isNaN(value) && comparison.compare(value, zero) <= 0
            );
        }
    }

    private static final class NumericBuilderImpl<N extends Number>
            extends AbstractNumericBuilder<N, NumericValidatorBuilder<N>> implements NumericValidatorBuilder<N> {
        private NumericBuilderImpl(NumericAdapter<N> adapter) {
            super(adapter);
        }

        @Override
        protected NumericValidatorBuilder<N> self() {
            return this;
        }

        @Override
        protected NumericValidatorBuilder<N> newScope() {
            return new NumericBuilderImpl<>(adapter);
        }
    }

    private static final class FloatingBuilderImpl<N extends Number> extends
            AbstractNumericBuilder<N, FloatingPointValidatorBuilder<N>> implements FloatingPointValidatorBuilder<N> {
        private final Predicate<? super N> finite;

        private FloatingBuilderImpl(NumericAdapter<N> adapter, Predicate<? super N> finite) {
            super(adapter);
            this.finite = Objects.requireNonNull(finite);
        }

        @Override
        protected FloatingPointValidatorBuilder<N> self() {
            return this;
        }

        @Override
        protected FloatingPointValidatorBuilder<N> newScope() {
            return new FloatingBuilderImpl<>(adapter, finite);
        }

        @Override
        public FloatingPointValidatorBuilder<N> finite(String code, String message) {
            return builtIn(this, code, message, Collections.emptyMap(), finite);
        }
    }

    private static final class DecimalBuilderImpl extends AbstractNumericBuilder<BigDecimal, DecimalValidatorBuilder>
            implements DecimalValidatorBuilder {
        private DecimalBuilderImpl() {
            super(BIG_DECIMAL_NUMERIC_ADAPTER);
        }

        @Override
        protected DecimalValidatorBuilder self() {
            return this;
        }

        @Override
        protected DecimalValidatorBuilder newScope() {
            return new DecimalBuilderImpl();
        }
    }

    private static final class TemporalBuilderImpl<T extends TemporalAccessor>
            extends AbstractNodeBuilder<T, TemporalValidatorBuilder<T>> implements TemporalValidatorBuilder<T> {
        private final TemporalAdapter<T> adapter;

        private TemporalBuilderImpl(TemporalAdapter<T> adapter) {
            this.adapter = Objects.requireNonNull(adapter);
        }

        @Override
        protected TemporalValidatorBuilder<T> self() {
            return this;
        }

        @Override
        protected TemporalValidatorBuilder<T> newScope() {
            return new TemporalBuilderImpl<>(adapter);
        }

        @Override
        public TemporalValidatorBuilder<T> before(T bound, String code, String message) {
            Objects.requireNonNull(bound);
            TemporalAdapter<T> comparison = adapter;
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("before", bound),
                    value -> comparison.before(value, bound)
            );
        }

        @Override
        public TemporalValidatorBuilder<T> after(T bound, String code, String message) {
            Objects.requireNonNull(bound);
            TemporalAdapter<T> comparison = adapter;
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap(CODE_AFTER, bound),
                    value -> comparison.before(bound, value)
            );
        }

        private TemporalValidatorBuilder<T> relative(String code, String message, RelativeTimeMode mode) {
            registerCondition(this, new RelativeTemporalCondition<>(code, message, adapter, mode));
            return self();
        }

        @Override
        public TemporalValidatorBuilder<T> past(String code, String message) {
            return relative(code, message, RelativeTimeMode.PAST);
        }

        @Override
        public TemporalValidatorBuilder<T> pastOrPresent(String code, String message) {
            return relative(code, message, RelativeTimeMode.PAST_OR_PRESENT);
        }

        @Override
        public TemporalValidatorBuilder<T> future(String code, String message) {
            return relative(code, message, RelativeTimeMode.FUTURE);
        }

        @Override
        public TemporalValidatorBuilder<T> futureOrPresent(String code, String message) {
            return relative(code, message, RelativeTimeMode.FUTURE_OR_PRESENT);
        }
    }

    private static final class ContainerBuilderImpl<C, E, EB extends NodeBuilder<E, EB>> extends
            AbstractNodeBuilder<C, ContainerValidatorBuilder<C, E, EB>> implements ContainerValidatorBuilder<C, E, EB> {
        private final ContainerAdapter<C, E> adapter;

        private final Supplier<? extends EB> members;

        private ContainerBuilderImpl(ContainerAdapter<C, E> adapter, Supplier<? extends EB> members) {
            this.adapter = Objects.requireNonNull(adapter);
            this.members = Objects.requireNonNull(members);
        }

        @Override
        protected ContainerValidatorBuilder<C, E, EB> self() {
            return this;
        }

        @Override
        protected ContainerValidatorBuilder<C, E, EB> newScope() {
            return new ContainerBuilderImpl<>(adapter, members);
        }

        @Override
        public ContainerValidatorBuilder<C, E, EB> notEmpty(String code, String message) {
            ContainerAdapter<C, E> access = adapter;
            return builtIn(this, code, message, Collections.emptyMap(), value -> access.size(value) > 0);
        }

        @Override
        public ContainerValidatorBuilder<C, E, EB> minSize(int bound, String code, String message) {
            if (bound < 0)
                throw new IllegalArgumentException("Size bound must be non-negative");
            ContainerAdapter<C, E> access = adapter;
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("minSize", bound),
                    value -> access.size(value) >= bound
            );
        }

        @Override
        public ContainerValidatorBuilder<C, E, EB> maxSize(int bound, String code, String message) {
            if (bound < 0)
                throw new IllegalArgumentException("Size bound must be non-negative");
            ContainerAdapter<C, E> access = adapter;
            return builtIn(
                    this,
                    code,
                    message,
                    Collections.singletonMap("maxSize", bound),
                    value -> access.size(value) <= bound
            );
        }

        @Override
        public ContainerValidatorBuilder<C, E, EB> validateEach(Consumer<? super EB> ruleConsumer) {
            Objects.requireNonNull(ruleConsumer);
            EB child = Objects.requireNonNull(members.get());
            ruleConsumer.accept(child);
            registerCondition(this, new EachValidationConditionBuilder<>(adapter, child));
            return self();
        }
    }

    private static final class OptionalBuilderImpl<O, V, VB extends NodeBuilder<V, VB>> extends
            AbstractNodeBuilder<O, OptionalValidatorBuilder<O, V, VB>> implements OptionalValidatorBuilder<O, V, VB> {
        private final OptionalAdapter<O, V> adapter;

        private final Supplier<? extends VB> values;

        private OptionalBuilderImpl(OptionalAdapter<O, V> adapter, Supplier<? extends VB> values) {
            this.adapter = Objects.requireNonNull(adapter);
            this.values = Objects.requireNonNull(values);
        }

        @Override
        protected OptionalValidatorBuilder<O, V, VB> self() {
            return this;
        }

        @Override
        protected OptionalValidatorBuilder<O, V, VB> newScope() {
            return new OptionalBuilderImpl<>(adapter, values);
        }

        @Override
        public OptionalValidatorBuilder<O, V, VB> isPresent(String code, String message) {
            OptionalAdapter<O, V> access = adapter;
            return rule(code, message, value -> value != null && access.present(value));
        }

        @Override
        public OptionalValidatorBuilder<O, V, VB> presentValue(Consumer<? super VB> rules) {
            Objects.requireNonNull(rules);
            VB child = Objects.requireNonNull(values.get());
            rules.accept(child);
            registerCondition(this, new PresentValueValidationConditionBuilder<>(adapter, child));
            return self();
        }
    }

    private static final class BuilderFactories {

        private static <R> Builder<R> objectBuilder() {
            return new ObjectBuilderImpl<>();
        }

        private static StringValidatorBuilder stringBuilder() {
            return new StringBuilderImpl();
        }

        private static BooleanValidatorBuilder booleanBuilder() {
            return new BooleanBuilderImpl();
        }

        public static <C extends CharSequence> CharSequenceValidatorBuilder<C> charSequenceBuilder() {
            return new CharSequenceBuilderImpl<>();
        }

        public static CharacterValidatorBuilder characterBuilder() {
            return new CharacterBuilderImpl();
        }

        public static <E extends Enum<E>> EnumValidatorBuilder<E> enumBuilder() {
            return new EnumBuilderImpl<>();
        }

        public static <N extends Number> NumericValidatorBuilder<N> numericBuilder(NumericAdapter<N> adapter) {
            return new NumericBuilderImpl<>(adapter);
        }

        public static <N extends Number> FloatingPointValidatorBuilder<N> floatingPointBuilder(
                NumericAdapter<N> adapter,
                Predicate<? super N> finite
        ) {
            return new FloatingBuilderImpl<>(adapter, finite);
        }

        public static DecimalValidatorBuilder decimalBuilder() {
            return new DecimalBuilderImpl();
        }

        public static <T extends TemporalAccessor> TemporalValidatorBuilder<T> temporalBuilder(
                TemporalAdapter<T> adapter
        ) {
            return new TemporalBuilderImpl<>(adapter);
        }

        public static <C extends Iterable<? extends E>, E> ContainerValidatorBuilder<C, E, Builder<E>> iterableBuilder() {
            ContainerAdapter<C, E> adapter = new ContainerAdapter<C, E>() {
                @Override
                public int size(C value) {
                    int count = 0;
                    for (E ignored : value) {
                        count++;
                    }
                    return count;
                }

                @Override
                public Iterator<? extends E> iterator(C value) {
                    return value.iterator();
                }
            };
            return new ContainerBuilderImpl<>(adapter, BuilderFactories::objectBuilder);
        }

        private static <E> ContainerValidatorBuilder<E[], E, Builder<E>> arrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    BuilderFactories::objectBuilder
            );
        }

        private static <K, V, M extends Map<K, V>> ContainerValidatorBuilder<M, Map.Entry<K, V>, Builder<Map.Entry<K, V>>> mapBuilder() {
            ContainerAdapter<M, Map.Entry<K, V>> adapter = new ContainerAdapter<M, Map.Entry<K, V>>() {
                @Override
                public int size(M value) {
                    return value.size();
                }

                @Override
                public Iterator<Map.Entry<K, V>> iterator(M value) {
                    return value.entrySet().iterator();
                }
            };
            return new ContainerBuilderImpl<>(adapter, BuilderFactories::objectBuilder);
        }

        private static ContainerValidatorBuilder<boolean[], Boolean, BooleanValidatorBuilder> booleanArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    BooleanBuilderImpl::new
            );
        }

        private static ContainerValidatorBuilder<char[], Character, CharacterValidatorBuilder> charArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    CharacterBuilderImpl::new
            );
        }

        private static ContainerValidatorBuilder<byte[], Byte, NumericValidatorBuilder<Byte>> byteArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new NumericBuilderImpl<>(BYTE_NUMERIC_ADAPTER)
            );
        }

        private static ContainerValidatorBuilder<short[], Short, NumericValidatorBuilder<Short>> shortArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new NumericBuilderImpl<>(SHORT_NUMERIC_ADAPTER)
            );
        }

        private static ContainerValidatorBuilder<int[], Integer, NumericValidatorBuilder<Integer>> intArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new NumericBuilderImpl<>(INTEGER_NUMERIC_ADAPTER)
            );
        }

        private static ContainerValidatorBuilder<long[], Long, NumericValidatorBuilder<Long>> longArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new NumericBuilderImpl<>(LONG_NUMERIC_ADAPTER)
            );
        }

        private static ContainerValidatorBuilder<float[], Float, FloatingPointValidatorBuilder<Float>> floatArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new FloatingBuilderImpl<>(FLOAT_NUMERIC_ADAPTER, Float::isFinite)
            );
        }

        private static ContainerValidatorBuilder<double[], Double, FloatingPointValidatorBuilder<Double>> doubleArrayBuilder() {
            return new ContainerBuilderImpl<>(
                    Validator.indexed(value -> value.length, (value, index) -> value[index]),
                    () -> new FloatingBuilderImpl<>(DOUBLE_NUMERIC_ADAPTER, Double::isFinite)
            );
        }

        private static <V> OptionalValidatorBuilder<Optional<V>, V, Builder<V>> optionalBuilder() {
            OptionalAdapter<Optional<V>, V> adapter = new OptionalAdapter<Optional<V>, V>() {
                @Override
                public boolean present(Optional<V> value) {
                    return value.isPresent();
                }

                @Override
                public V value(Optional<V> value) {
                    return value.get();
                }
            };
            return new OptionalBuilderImpl<>(adapter, BuilderFactories::objectBuilder);
        }

        private static OptionalValidatorBuilder<OptionalInt, Integer, NumericValidatorBuilder<Integer>> optionalIntBuilder() {
            OptionalAdapter<OptionalInt, Integer> adapter = new OptionalAdapter<OptionalInt, Integer>() {
                @Override
                public boolean present(OptionalInt value) {
                    return value.isPresent();
                }

                @Override
                public Integer value(OptionalInt value) {
                    return value.getAsInt();
                }
            };
            return new OptionalBuilderImpl<>(adapter, () -> new NumericBuilderImpl<>(INTEGER_NUMERIC_ADAPTER));
        }

        private static OptionalValidatorBuilder<OptionalLong, Long, NumericValidatorBuilder<Long>> optionalLongBuilder() {
            OptionalAdapter<OptionalLong, Long> adapter = new OptionalAdapter<OptionalLong, Long>() {
                @Override
                public boolean present(OptionalLong value) {
                    return value.isPresent();
                }

                @Override
                public Long value(OptionalLong value) {
                    return value.getAsLong();
                }
            };
            return new OptionalBuilderImpl<>(adapter, () -> new NumericBuilderImpl<>(LONG_NUMERIC_ADAPTER));
        }

        private static OptionalValidatorBuilder<OptionalDouble, Double, FloatingPointValidatorBuilder<Double>> optionalDoubleBuilder() {
            OptionalAdapter<OptionalDouble, Double> adapter = new OptionalAdapter<OptionalDouble, Double>() {
                @Override
                public boolean present(OptionalDouble value) {
                    return value.isPresent();
                }

                @Override
                public Double value(OptionalDouble value) {
                    return value.getAsDouble();
                }
            };
            return new OptionalBuilderImpl<>(
                    adapter, () -> new FloatingBuilderImpl<>(DOUBLE_NUMERIC_ADAPTER, Double::isFinite)
            );
        }
    }

    public static final class AnyOfOptions<T, B extends NodeBuilder<T, B>> {
        private final Supplier<? extends B> factory;

        private final List<B> builderOptions = new ArrayList<>();

        private AnyOfOptions(Supplier<? extends B> factory) {
            this.factory = Objects.requireNonNull(factory);
        }

        public AnyOfOptions<T, B> option(Consumer<? super B> ruleConsumer) {
            Objects.requireNonNull(ruleConsumer);
            B child = Objects.requireNonNull(factory.get());
            ruleConsumer.accept(child);
            builderOptions.add(child);
            return this;
        }
    }

    private static final class CurrentNodeValidationCondition<T>
            implements ValidationConditionBuilder<T>, ValidationCondition<T> {

        private final String code;

        private final String message;

        private final Predicate<? super T> predicate;

        private CurrentNodeValidationCondition(String code, String message, Predicate<? super T> predicate) {
            requireNonBlank(code);
            Objects.requireNonNull(message);
            Objects.requireNonNull(predicate);

            this.code = code;
            this.message = message;
            this.predicate = predicate;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            ArrayList<ValidationError> errors = new ArrayList<>();
            try {
                boolean test = this.predicate.test(instance);
                if (!test) {
                    errors.add(new ValidationError(path, this.code, this.message));
                }
            } catch (RuntimeException e) {
                String message = Try.to(e::getMessage).orElse(null);
                errors.add(
                        new ValidationError(
                                path, DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED,
                                e.getClass().getName() + ": " + message
                        )
                );
            }
            return Collections.unmodifiableList(errors);
        }

        @Override
        public ValidationCondition<T> build() {
            return this;
        }
    }

    private static final class FieldValidationConditionBuilder<T, R> implements ValidationConditionBuilder<T> {

        private final String name;

        private final Function<? super T, ? extends R> extractor;

        private final NodeBuilder<R, ?> builder;

        private FieldValidationConditionBuilder(
                String name,
                Function<? super T, ? extends R> extractor,
                NodeBuilder<R, ?> builder
        ) {
            requireNonBlank(name);
            Objects.requireNonNull(extractor);
            Objects.requireNonNull(builder);

            this.name = name;
            this.extractor = extractor;
            this.builder = builder;
        }

        @Override
        public ValidationCondition<T> build() {
            return new FieldValidationCondition<>(this.name, this.extractor, builder.build());
        }

    }

    private static final class FieldValidationCondition<T, R> implements ValidationCondition<T> {

        private final String name;

        private final Function<? super T, ? extends R> extractor;

        private final Validator<R> childValidator;

        private FieldValidationCondition(
                String name,
                Function<? super T, ? extends R> extractor,
                Validator<R> childValidator
        ) {
            this.name = name;
            this.extractor = extractor;
            this.childValidator = childValidator;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            path = path + "." + this.name;
            try {
                if (instance == null) {
                    ArrayList<ValidationError> errors = new ArrayList<>();
                    errors.add(
                            new ValidationError(
                                    path, "validation.skipped",
                                    "Validation skipped as the parent instance is null"
                            )
                    );
                    return Collections.unmodifiableList(errors);
                }

                R fieldInstance = this.extractor.apply(instance);
                return this.childValidator.validate(fieldInstance, path, context);
            } catch (RuntimeException e) {
                String message = Try.to(e::getMessage).orElse(null);
                ArrayList<ValidationError> errors = new ArrayList<>();
                errors.add(
                        new ValidationError(
                                path, DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED,
                                e.getClass().getName() + ": " + message
                        )
                );
                return Collections.unmodifiableList(errors);
            }
        }
    }

    private static final class IncludedValidatorValidationCondition<T>
            implements ValidationConditionBuilder<T>, ValidationCondition<T> {
        private final Validator<? super T> validator;

        private IncludedValidatorValidationCondition(Validator<? super T> validator) {
            Objects.requireNonNull(validator);
            this.validator = validator;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            return validator.validate(instance, path, context);
        }

        @Override
        public ValidationCondition<T> build() {
            return this;
        }
    }

    private static final class ConditionalValidationConditionBuilder<T> implements ValidationConditionBuilder<T> {

        private final Predicate<? super T> predicate;

        private final NodeBuilder<T, ?> builder;

        private ConditionalValidationConditionBuilder(
                Predicate<? super T> predicate,
                NodeBuilder<T, ?> builder
        ) {
            Objects.requireNonNull(predicate);
            Objects.requireNonNull(builder);

            this.predicate = predicate;
            this.builder = builder;
        }

        @Override
        public ValidationCondition<T> build() {
            return new ConditionalValidationCondition<>(this.predicate, builder.build());
        }
    }

    private static final class ConditionalValidationCondition<T> implements ValidationCondition<T> {

        private final Predicate<? super T> predicate;

        private final Validator<T> validator;

        private ConditionalValidationCondition(Predicate<? super T> predicate, Validator<T> validator) {
            this.predicate = predicate;
            this.validator = validator;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            try {
                if (this.predicate.test(instance)) {
                    return validator.validate(instance, path, context);
                }
            } catch (RuntimeException e) {
                String message = Try.to(e::getMessage).orElse(null);
                ArrayList<ValidationError> errors = new ArrayList<>();
                errors.add(
                        new ValidationError(
                                path, DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED,
                                e.getClass().getName() + ": " + message
                        )
                );
                return Collections.unmodifiableList(errors);
            }
            return Collections.emptyList();
        }
    }

    private static final class CustomValidationCondition<T>
            implements ValidationConditionBuilder<T>, ValidationCondition<T> {

        private final BiConsumer<? super T, ? super ErrorSink> callback;

        private CustomValidationCondition(BiConsumer<? super T, ? super ErrorSink> callback) {
            Objects.requireNonNull(callback);
            this.callback = callback;
        }

        @Override
        public ValidationCondition<T> build() {
            return this;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            ArrayList<ValidationError> validationErrors = new ArrayList<>();
            ErrorSink errorSink = new ErrorSink(path, validationErrors::add);
            try {
                try {
                    callback.accept(instance, errorSink);
                } finally {
                    errorSink.markClosed();
                }
            } catch (RuntimeException e) {
                String message = Try.to(e::getMessage).orElse(null);
                validationErrors.add(
                        new ValidationError(
                                path, DEFAULT_MESSAGE_VALIDATION_EXECUTION_FAILED,
                                e.getClass().getName() + ": " + message
                        )
                );

            }
            return Collections.unmodifiableList(validationErrors);
        }
    }

    private static final class AnyOfValidationConditionBuilder<T, B extends NodeBuilder<T, B>>
            implements ValidationConditionBuilder<T> {

        private final String code;

        private final String message;

        private final AnyOfOptions<T, B> anyOfOptions;

        private AnyOfValidationConditionBuilder(String code, String message, AnyOfOptions<T, B> anyOfOptions) {
            this.code = code;
            this.message = message;
            this.anyOfOptions = anyOfOptions;
            requireNonBlank(code);
            Objects.requireNonNull(message);
            Objects.requireNonNull(anyOfOptions);
        }

        @Override
        public ValidationCondition<T> build() {
            if (anyOfOptions.builderOptions.isEmpty()) {
                throw new IllegalStateException("Validation condition requires at least one option");
            }

            List<Validator<T>> validators = anyOfOptions.builderOptions.stream()
                    .map(B::build)
                    .collect(Collectors.toList());

            return new AnyOfValidationCondition<>(code, message, validators);
        }
    }

    private static final class AnyOfValidationCondition<T> implements ValidationCondition<T> {

        private final String code;

        private final String message;

        private final List<Validator<T>> validators;

        private AnyOfValidationCondition(String code, String message, List<Validator<T>> validators) {
            this.code = code;
            this.message = message;
            this.validators = validators;
        }

        @Override
        public List<ValidationError> validate(T instance, String path, ValidationContext context) {
            List<Map<String, ?>> attributesEntry = new ArrayList<>();
            for (int i = 0; i < validators.size(); i++) {
                Validator<T> validator = validators.get(i);
                List<ValidationError> errors = validator.validate(instance, path, context);
                if (errors.isEmpty()) {
                    return Collections.emptyList();
                }
                HashMap<String, Object> map = new HashMap<>();
                map.put("optionIndex", i);
                map.put("errors", errors);
                attributesEntry.add(Collections.unmodifiableMap(map));
            }
            HashMap<String, List<Map<String, ?>>> attributesMap = new HashMap<>();
            attributesMap.put("optionFailures", Collections.unmodifiableList(attributesEntry));
            ArrayList<ValidationError> errors = new ArrayList<>();
            errors.add(new ValidationError(path, code, message, Collections.unmodifiableMap(attributesMap)));
            return Collections.unmodifiableList(errors);
        }
    }

    private static final class EachValidationConditionBuilder<C, E> implements ValidationConditionBuilder<C> {
        private final ContainerAdapter<C, E> adapter;

        private final NodeBuilder<E, ?> child;

        private EachValidationConditionBuilder(ContainerAdapter<C, E> adapter, NodeBuilder<E, ?> child) {
            this.adapter = adapter;
            this.child = child;
        }

        @Override
        public ValidationCondition<C> build() {
            return new EachValidationCondition<>(adapter, child.build());
        }
    }

    private static final class EachValidationCondition<C, E> implements ValidationCondition<C> {
        private final ContainerAdapter<C, E> adapter;

        private final Validator<E> child;

        private EachValidationCondition(ContainerAdapter<C, E> adapter, Validator<E> child) {
            this.adapter = adapter;
            this.child = child;
        }

        @Override
        public List<ValidationError> validate(C value, String path, ValidationContext context) {
            if (value == null) {
                return Collections.singletonList(
                        new ValidationError(path, "validation.skipped", "Member traversal blocked by a null container")
                );
            }
            List<ValidationError> errors = new ArrayList<>();
            try {
                Iterator<? extends E> iterator = adapter.iterator(value);
                int index = 0;
                while (iterator.hasNext()) {
                    E member = iterator.next();
                    errors.addAll(child.validate(member, path + "[" + index + "]", context));
                    index++;
                }
            } catch (RuntimeException failure) {
                errors.add(executionFailure(path, failure));
            }
            return Collections.unmodifiableList(errors);
        }
    }

    private static final class PresentValueValidationConditionBuilder<O, V> implements ValidationConditionBuilder<O> {
        private final OptionalAdapter<O, V> adapter;

        private final NodeBuilder<V, ?> child;

        private PresentValueValidationConditionBuilder(OptionalAdapter<O, V> adapter, NodeBuilder<V, ?> child) {
            this.adapter = adapter;
            this.child = child;
        }

        @Override
        public ValidationCondition<O> build() {
            return new PresentValueValidationCondition<>(adapter, child.build());
        }
    }

    private static final class PresentValueValidationCondition<O, V> implements ValidationCondition<O> {
        private final OptionalAdapter<O, V> adapter;

        private final Validator<V> child;

        private PresentValueValidationCondition(OptionalAdapter<O, V> adapter, Validator<V> child) {
            this.adapter = adapter;
            this.child = child;
        }

        @Override
        public List<ValidationError> validate(O value, String path, ValidationContext context) {
            try {
                if (value == null || !adapter.present(value)) {
                    return Collections.singletonList(
                            new ValidationError(
                                    path, "validation.skipped", "Value traversal blocked by an absent optional value"
                            )
                    );
                }
                return child.validate(adapter.value(value), path, context);
            } catch (RuntimeException failure) {
                return Collections.singletonList(executionFailure(path, failure));
            }
        }
    }

    private static final class RelativeTemporalCondition<T>
            implements ValidationConditionBuilder<T>, ValidationCondition<T> {
        private final String code;

        private final String message;

        private final TemporalAdapter<T> adapter;

        private final RelativeTimeMode mode;

        private RelativeTemporalCondition(
                String code,
                String message,
                TemporalAdapter<T> adapter,
                RelativeTimeMode mode
        ) {
            requireNonBlank(code);
            this.message = Objects.requireNonNull(message);
            this.code = code;
            this.adapter = Objects.requireNonNull(adapter);
            this.mode = Objects.requireNonNull(mode);
        }

        @Override
        public ValidationCondition<T> build() {
            return this;
        }

        @Override
        public List<ValidationError> validate(T value, String path, ValidationContext context) {
            try {
                if (value != null) {
                    T now = adapter.current(context.instant, context.zone);
                    boolean passes;
                    switch (mode) {
                        case PAST:
                            passes = adapter.before(value, now);
                            break;
                        case PAST_OR_PRESENT:
                            passes = !adapter.before(now, value);
                            break;
                        case FUTURE:
                            passes = adapter.before(now, value);
                            break;
                        case FUTURE_OR_PRESENT:
                            passes = !adapter.before(value, now);
                            break;
                        default:
                            throw new AssertionError(mode);
                    }
                    if (passes)
                        return Collections.emptyList();
                }
                return Collections.singletonList(new ValidationError(path, code, message));
            } catch (RuntimeException failure) {
                return Collections.singletonList(executionFailure(path, failure));
            }
        }
    }

    private static final class ValidationContext {
        private final Instant instant;

        private final ZoneId zone;

        private ValidationContext(Instant instant, ZoneId zone) {
            this.instant = Objects.requireNonNull(instant);
            this.zone = Objects.requireNonNull(zone);
        }
    }

    public final static class ErrorSink {
        private final String path;

        private final Consumer<ValidationError> validationErrorConsumer;

        private final MutableContainer<Boolean> isClosed;

        private ErrorSink(String path, Consumer<ValidationError> validationErrorConsumer) {
            this(path, validationErrorConsumer, MutableContainer.of(false));
        }

        private ErrorSink(
                String path,
                Consumer<ValidationError> validationErrorConsumer,
                MutableContainer<Boolean> isClosed
        ) {
            requireNonBlank(path);
            Objects.requireNonNull(validationErrorConsumer);
            Objects.requireNonNull(isClosed);

            this.path = path;
            this.validationErrorConsumer = validationErrorConsumer;
            this.isClosed = isClosed;
        }

        public void add() {
            add(
                    Validator.DEFAULT_CODE_RULE_UNSATISFIED,
                    Validator.DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED,
                    new HashMap<>()
            );
        }

        public void add(String code) {
            add(
                    code,
                    Validator.DEFAULT_MESSAGE_RULE_WAS_NOT_SATISFIED,
                    new HashMap<>()
            );
        }

        public void add(String code, String message) {
            add(
                    code,
                    message,
                    new HashMap<>()
            );
        }

        public ErrorSink field(String name) {
            requireOpen();
            requireNonBlank(name);
            validateFieldName(name);
            return new ErrorSink(path + "." + name, validationErrorConsumer, isClosed);
        }

        public ErrorSink atIndex(int atIndex) {
            requireOpen();
            if (atIndex < 0) {
                throw new IllegalArgumentException("atIndex must be greater than or equal to zero");
            }
            return new ErrorSink(path + "[" + atIndex + "]", validationErrorConsumer, isClosed);
        }

        public void add(String code, String message, Map<String, ?> attributes) {
            requireOpen();
            validationErrorConsumer.accept(new ValidationError(path, code, message, attributes));
        }

        private void requireOpen() {
            if (this.isClosed.getValue()) {
                throw new IllegalStateException("ErrorSink is closed");
            }
        }

        private void markClosed() {
            this.isClosed.setValue(true);
        }
    }
}
