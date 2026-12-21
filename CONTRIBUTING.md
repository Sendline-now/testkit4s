# Contributing

[← back to the README](README.md)

Thank you for helping. Issues and pull requests are welcome; for anything larger than a fix, open an issue first so
we can agree on the shape before you write it.

## Building

You need `JDK 25` and `sbt`. Docker is needed only for the integration tests. The build compiles to `Java 17` class
files; `TESTKIT4S_TEST_JAVA_HOME` runs the unit tests on another JDK, as the CI jobs for Java 17 and 21 do. The build
reads it when it loads, and an sbt server that is already running keeps the value it started with, so run
`sbt shutdown` before you change it.

```bash
sbt Test/compile    # everything, with warnings as errors
sbt test            # unit tests, no Docker
sbt it/test         # every runtime and test framework against real containers
sbt scalafmtAll     # format; CI checks it with scalafmtCheckAll
```

## Layout

| directory | module |
| --- | --- |
| `core` | `testkit4s-core`: services, lifetimes, leases and the registry |
| `testcontainers` | `testkit4s-testcontainers`: containers and the ready-made services |
| `runtime/{cats,zio,kyo,rapid}` | one module per effect runtime |
| `framework/{scalatest,munit,weaver,zio-test}` | one module per test framework |
| `it` | integration tests, not published |

`core` depends on no runtime, no test framework and no Docker client, and should stay that way.

## Tests

- A unit test that needs a service uses a fake `Service`; only `it` starts containers.
- An integration test fails when its environment is missing. It never cancels or skips itself: a canceled test reads
  as fine at a glance, and a whole group of them can stop running unnoticed. That is the problem this library exists
  to solve.
- Test names are sentences that say what is expected and, when it is not obvious, why.

## Docker in WSL

On Windows with Docker Engine inside WSL rather than Docker Desktop, run `sbt it/test` from a Linux checkout inside
WSL. Testcontainers on Windows looks for Docker Desktop's named pipe and does not find the engine in WSL.

## Style

- Scala 3 syntax: colon bodies for classes, objects, traits and enums; `if … then … else`; no `with` between parents.
- Imports in blocks (`java`, `scala`, third-party, then `testkit4s`), each block ordered by line length, with `given`
  imports last.
- No comments in `src/main`: a name, a type or a test should say it instead.
