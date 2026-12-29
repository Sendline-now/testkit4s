# Changelog

[← back to the README](README.md)

Notable changes per release.

## Unreleased

### Dependencies

- `ClickHouseContainer` starts ClickHouse 26.8.79.8 and `ValkeyContainer` Valkey 8.1.13.
- cats-effect 3.7.2. The build uses sbt 2.1.4.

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
