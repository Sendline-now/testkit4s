# Changelog

[← back to the README](README.md)

Notable changes per release.

## Unreleased

### Changed

- ZIO 2.2.0.
- `ClickHouseContainer` starts ClickHouse 26.8.83.3 and `SurrealContainer` SurrealDB 4.1.6.

## 1.0.0

Not binary compatible with `0.2.x`. Most suites only need to be recompiled:
[Upgrading from 0.2.x to 1.0.0](COMPATIBILITY.md#upgrading-from-02x-to-100).

### Added

- **`testkit4s-ox`, a fifth runtime.** Inside an [ox](https://ox.softwaremill.com) scope `service.scoped()` returns
  the running service and gives it back when the scope ends, and `service.lease()` returns the lease. Needs `Java 21`.
  See [Runtimes](docs/runtimes.md#ox).
- **`OpenSearchContainer` and `SurrealContainer`.** [Ready-made services](docs/services.md) has what they start and
  hand over.
- **A service that died during the run is started again.** A container that was killed or ran out of memory used to
  stay in the registry, and every later suite got its dead address. `Running` has a new member, `alive`, and the
  registry asks it before it hands a service over. The exit code and the last lines of a container that stopped by
  itself go to the error stream. See [Lifetimes and sharing](docs/sharing.md#a-service-that-died).
- `service.instance(label)`: the same service once more under a key of its own, for a suite that must not share its
  server. `Service(name)(...)`, whose key is its name.
- `Names.unique(prefix)`: a name for a database, an index or a key prefix that no other suite has.
- `ContainerService(name, spec, configure)`: a function on the Testcontainers container, for a file to copy in or
  anything else that `ContainerSpec` has no word for. See
  [Your own container](docs/containers.md#what-containerspec-has-no-word-for).
- `MongoContainer.withArguments(...)` passes arguments to `mongod`, and `ClickHouseContainer.withCredentials(...)`
  starts the server with a user and a password.

### Changed

- `Readiness.LogLine(pattern)` looks for the pattern inside a line. It used to compare the pattern with the whole
  line, so `LogLine("Ready to accept connections")` never matched. A pattern with `.*` on both sides matches as
  before. When no line matches in time, the reason is `no line of its log matched '<pattern>' within <time>`.
- `Valkey` has a third field, `uri`, and `Valkey.fromUri` keeps the address as it was given. It used to build
  `redis://host:port` again, so `rediss://:secret@cache:6380/2` lost its TLS, its password and its database.
- In a JVM that is kept between runs, as sbt is without `Test / fork`, the first request of a run stops the services
  that the run before left. They used to stay until that JVM exited, one more set of containers with every run.
- A failure to get a Docker client says `Docker is not reachable` only when Testcontainers finds no Docker. When
  Docker answers and Testcontainers cannot prepare it, for example cannot pull its cleanup container, the reason is
  `Testcontainers could not use Docker:` and what it failed with.
- A value from the environment is trimmed before `orExternal` reads it.
- A service that is read after its suite ended says so. It used to say that it was read before the suite started it.

### Fixed

- **An interrupted start was remembered as a failed one.** A thread that was interrupted while a container started
  got a `ServiceUnavailable`, every later suite failed with `it failed to start earlier in this run`, the registry
  kept counting the suite as a holder, and a thread kept asking the container for up to two minutes. Now the thread
  gets an `InterruptedException`, the container is removed, and the next suite starts the service again. This is
  what a timeout on `Kyo`, `rapid` and `ox` does to a start.
- A suite that waited for another suite's start could not be interrupted. Neither could a test that waited for a
  lazy service.
- A service on `Lifetime.Suite` that was still held when the JVM exited was not stopped. Where Testcontainers'
  cleanup container is switched off, its container stayed.
- A suite that asked for a service while the JVM was exiting started one that nothing stopped. It fails with the
  reason now. A start that is running at that moment is interrupted, and the exit waits for it for 10 seconds at
  most. It used to wait for the whole start.
- A start that ended with an `Error`, such as a `NoClassDefFoundError`, left the suite counted as a holder.
- `ServiceSuite` with `OneInstancePerTest` or `ParallelTestExecution` failed every test with
  `is read before the suite started it`.
- `ServiceSuite` stopped releasing at the first service that failed to stop, and the ones declared before it stayed
  held.

### Dependencies

- `ClickHouseContainer` starts ClickHouse 26.8.79.8 and `ValkeyContainer` Valkey 8.1.13.
- cats-effect 3.7.2. `testkit4s-ox` is built against ox 1.1.3. The build uses sbt 2.1.4.

## 0.2.1

### Changed

- The `orExternal` hint stands right under the reason, above the container's last lines. It used to follow them, up
  to twenty lines away from the reason.

## 0.2.0

Four changes from the first real use of the library.

### Added

- `lazyService(...)` in `ServiceSuite` and `ServiceFixture.lazily(...)` in `munit`: a service that starts when a
  test first reads it. When it cannot start, only the tests that read it fail, and the rest of the suite runs. With
  `service(...)` and `ServiceFixture(...)` every test of the suite fails, as before.
- `ClickHouse.fromUri` reads `clickhouse://host:port`, `tcp://host:port` or `http://host:port`, with the user and
  the password when the address names them. The port the address does not name is ClickHouse's standard one.

### Changed

- A start that failed is remembered for the run. A later request for the same service fails at once with
  `it failed to start earlier in this run:` and the first reason. Before, every suite started the container again and
  waited for its whole startup timeout. `Services.stopAll()` forgets the failure.

### Fixed

- A failure with the `orExternal` hint had the same failure without the hint as its cause, so a test report printed
  the reason twice. The cause is now what the container failed with.

## 0.1.0

The first release.

### Added

- `testkit4s-core`: `Service`, `Running`, `Lease`, `Lifetime.Run` and `Lifetime.Suite`, and one registry per JVM that
  starts a service once however many suites ask for it, also when they ask at the same moment. A service that cannot
  start raises `ServiceUnavailable` with its name and the reason. A failed start is not remembered, so the next suite
  tries again. `service.map(f)` shares the container of the service it is mapped from. `service.orExternal(variable)`
  uses an address from the environment instead of starting anything.
- `testkit4s-testcontainers`: `MongoContainer` (standalone, or a single-node replica set with its primary elected),
  `ClickHouseContainer`, `ValkeyContainer`, and `ContainerSpec` with `ContainerService` for any other image. Ready
  means a log line, an HTTP status, a command that succeeds, or open ports. Containers carry the label
  `testkit4s.service`.
- A container that does not start fails with the real reason, not with Testcontainers' outer "Container startup
  failed": the image that could not be pulled, the exit code, or what the container waited for. When the container
  ran, its last 20 log lines follow. A container that exits while it is starting fails at once, not when the startup
  timeout ends.
- `testkit4s-cats`, `testkit4s-zio`, `testkit4s-kyo`, `testkit4s-rapid`: a service as a `Resource`, a scoped `ZIO` and
  a `ZLayer`, a `Scope`d `Kyo` computation, and a `rapid` `Task`. Their packages are `testkit4s.runtime.<runtime>`.
- `testkit4s-scalatest`, `testkit4s-munit`, `testkit4s-weaver`, `testkit4s-zio-test`: `ServiceSuite`,
  `ServiceFixture`, `ServiceIOSuite` and `ServiceSpec`. Their packages are `testkit4s.framework.<framework>`.
- Every artifact is compiled to `Java 17` class files. `testkit4s-rapid` needs `Java 21` and `testkit4s-kyo`
  `Java 25`, as `rapid` and `Kyo` do.
