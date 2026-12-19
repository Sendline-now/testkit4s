package testkit4s.it

import cats.effect.IO

import testkit4s.framework.weaver.ServiceIOSuite
import testkit4s.testcontainers.{ClickHouse, ClickHouseContainer}

object WeaverItSuite extends ServiceIOSuite[ClickHouse](ClickHouseContainer.default):

  test("a weaver suite reaches a ClickHouse that answers a query") { clickHouse =>
    IO.blocking(Probes.selectOne(clickHouse)).map(answer => expect(answer == "1"))
  }
