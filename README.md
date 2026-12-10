# Commons Lang Ext

[![Maven Central](https://img.shields.io/maven-central/v/org.zeplinko/commons-lang-ext)](https://central.sonatype.com/artifact/org.zeplinko/commons-lang-ext)
[![License](https://img.shields.io/github/license/Zeplinko/java-commons-lang-ext)](LICENSE)

Zeplinko Commons Lang Ext is a small library of types that make success, failure and absence explicit in Java method signatures. It runs on Java 8 and later.

It is part of [Zeplinko](https://github.com/Zeplinko), a home for independent open-source projects that share one set of rules for licensing, releases and security.

## Install

The library is on Maven Central as `org.zeplinko:commons-lang-ext`. The latest release is 1.3.2.

Maven:

```xml
<dependency>
  <groupId>org.zeplinko</groupId>
  <artifactId>commons-lang-ext</artifactId>
  <version>1.3.2</version>
</dependency>
```

Gradle:

```kotlin
implementation("org.zeplinko:commons-lang-ext:1.3.2")
```

It brings in one dependency, `jakarta.annotation:jakarta.annotation-api` 2.1.1, for the `@Nonnull` annotations in its signatures.

## What's in it

| Type                                | Reach for it when                                                                       |
| ----------------------------------- | --------------------------------------------------------------------------------------- |
| `Result`                            | A method returns a value or a typed error, and the caller must handle both.             |
| `Try`                               | Code may throw, and you want the exception as a value instead of a `try`/`catch` block. |
| `Either`                            | A value is one of two kinds, and neither of them is an error.                           |
| `Nullable`                          | A value may be absent, and you want `Optional`-style chaining on Java 8.                |
| `Container` and `Empty`             | You need a holder for one value, or a value that stands for "nothing".                  |
| `Retryable`                         | An operation should be retried with backoff, and you want to know why it stopped.       |
| `Scope`                             | You want `mutate`, `transform` and `execute` as expressions.                            |
| `UUID64`                            | You want UUIDs as short, URL-safe strings.                                              |
| `ThrowingFunction` and its siblings | A lambda needs to throw a checked exception.                                            |

Types and methods annotated `@Preview` may change or be removed in a future release without a deprecation cycle.

## Quick start

`Result` holds either data or an error whose type you choose:

```java
Result<Integer, String> parsePort(String text) {
    if (text.matches("\\d{1,5}")) {
        int port = Integer.parseInt(text);
        if (port >= 1 && port <= 65535) {
            return Result.success(port);
        }
    }
    return Result.failure("Not a port: " + text);
}

int port = parsePort(text)
    .onFailure(log::warn)
    .orElse(8080);
```

`Try` runs code that may throw, checked or unchecked, and keeps the exception instead of throwing it:

```java
int lines = Try.to(() -> Files.readAllLines(path))
    .map(List::size)
    .onFailure(e -> log.warn("Unreadable file", e))
    .orElse(0);
```

`Either` holds a left value or a right value, when both are valid answers:

```java
Either<String, Integer> input;
try {
    input = Either.right(Integer.parseInt(text));
} catch (NumberFormatException e) {
    input = Either.left(text);
}

String described = input.isRight()
    ? "the number " + input.getRight()
    : "the word " + input.getLeft();
```

`Nullable` works like `java.util.Optional`, with methods that later Java versions added to `Optional`:

```java
String city = Nullable.of(user.address())
    .map(Address::city)
    .orElse("Unknown");
```

## Documentation

- [API reference](https://javadoc.io/doc/org.zeplinko/commons-lang-ext/1.3.2): the Javadoc for 1.3.2. Each release on Maven Central also ships a sources jar and a Javadoc jar, so your IDE shows both.
- [Releases](https://github.com/Zeplinko/java-commons-lang-ext/releases): what changed in each version.

## Build from source

The library is built and tested on JDK 8 with the Maven wrapper:

```sh
make build   # formats the code with Spotless, then builds the jar
make test    # runs the tests
```

## Contributing

Issues and pull requests are welcome. Read the [contributing guide](https://github.com/Zeplinko/.github/blob/HEAD/CONTRIBUTING.md) first, and open pull requests against `develop`.

## Security

Please don't report vulnerabilities in public issues. Use **Security › Report a vulnerability** on this repository, as described in the [security policy](https://github.com/Zeplinko/.github/blob/HEAD/SECURITY.md).

## License

Commons Lang Ext is released under the [Apache License 2.0](LICENSE).
