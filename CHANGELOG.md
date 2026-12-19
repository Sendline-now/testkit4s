# Changelog

[← back to the README](README.md)

Notable changes per release.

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
