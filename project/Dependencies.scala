import sbt.*

object Dependencies {

  object Versions {
    val scala3 = "3.9.0"

    val testcontainers = "2.0.5"

    val catsEffect3       = "3.7.2"
    val catsEffectTesting = "1.8.0"

    val zio = "2.1.28"

    val kyo = "1.0.0-RC7"

    val rapid = "2.10.0"

    val ox = "1.1.3"

    val scalatest = "3.2.20"
    val munit     = "1.3.7"
    val weaver    = "0.13.2"

    val mongo = "5.17.0"

    val testcontainersScala = "0.44.1"
  }

  object Docker {
    val testcontainers = "org.testcontainers" % "testcontainers" % Versions.testcontainers
  }

  object Cats {
    val catsEffect3Kernel  = "org.typelevel" %% "cats-effect-kernel"            % Versions.catsEffect3
    val catsEffect3        = "org.typelevel" %% "cats-effect"                   % Versions.catsEffect3
    val catsEffect3Testing = "org.typelevel" %% "cats-effect-testing-scalatest" % Versions.catsEffectTesting
  }

  object Zio {
    val zio        = "dev.zio" %% "zio"          % Versions.zio
    val zioTest    = "dev.zio" %% "zio-test"     % Versions.zio
    val zioTestSbt = "dev.zio" %% "zio-test-sbt" % Versions.zio
  }

  object Kyo {
    val kyoCore = "io.getkyo" %% "kyo-core" % Versions.kyo
  }

  object Rapid {
    val rapidCore = "com.outr" %% "rapid-core" % Versions.rapid
    val rapidTest = "com.outr" %% "rapid-test" % Versions.rapid
  }

  object Ox {
    val oxCore = "com.softwaremill.ox" %% "core" % Versions.ox
  }

  object Frameworks {
    val scalatest = "org.scalatest" %% "scalatest"   % Versions.scalatest
    val munit     = "org.scalameta" %% "munit"       % Versions.munit
    val weaver    = "org.typelevel" %% "weaver-cats" % Versions.weaver
  }

  object Clients {
    val mongoSync = "org.mongodb" % "mongodb-driver-sync" % Versions.mongo
  }

  object TestcontainersScala {
    val scalatest  = "com.dimafeng" %% "testcontainers-scala-scalatest"  % Versions.testcontainersScala
    val munit      = "com.dimafeng" %% "testcontainers-scala-munit"      % Versions.testcontainersScala
    val mongo      = "com.dimafeng" %% "testcontainers-scala-mongodb"    % Versions.testcontainersScala
    val postgresql = "com.dimafeng" %% "testcontainers-scala-postgresql" % Versions.testcontainersScala

    val all: Seq[ModuleID] = Seq(scalatest, munit, mongo, postgresql)
  }

  object Testing {
    val scalatest = "org.scalatest" %% "scalatest" % Versions.scalatest % Test

    val all: Seq[ModuleID] = Seq(scalatest)
  }

}
