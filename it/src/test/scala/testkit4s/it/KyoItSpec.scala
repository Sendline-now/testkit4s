package testkit4s.it

import scala.concurrent.duration.*

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers
import kyo.{AllowUnsafe, Duration, KyoApp, Scope, Sync}

import testkit4s.runtime.kyo.scoped
import testkit4s.testcontainers.ClickHouseContainer

final class KyoItSpec extends AnyWordSpec, Matchers:

  private given AllowUnsafe = AllowUnsafe.embrace.danger

  "A kyo scope" should {

    "hand over a running ClickHouse inside the scope" in {
      val answer = Scope.run(ClickHouseContainer.default.scoped().map(clickHouse => Sync.defer(Probes.selectOne(clickHouse))))
      Sync.Unsafe.evalOrThrow(KyoApp.runAndBlock(Duration.fromScala(3.minutes))(answer)) shouldBe "1"
    }
  }
