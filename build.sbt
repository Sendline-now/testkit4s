import Dependencies.Versions

lazy val requiredJdk = 25

lazy val binaryCompatibleWith = Set("0.1.0", "0.2.0")

lazy val checkedJdk: Int = {
  val running = sys.props.getOrElse("java.specification.version", "unknown")
  val major   = running.split('.').headOption.flatMap(_.toIntOption).getOrElse(0)

  if (major < requiredJdk) {
    sys.error(
      s"testkit4s requires JDK $requiredJdk or newer; this build is running on JDK $running. " +
        "kyo ships Java 25 class files, so testkit4s-kyo cannot be compiled by an older JDK. " +
        "Point JAVA_HOME at a JDK 25 install (`cs java --jvm 25`, or `brew install openjdk@25`) and retry."
    )
  }

  major
}

Global / onLoad := {
  val _ = checkedJdk
  (Global / onLoad).value
}

lazy val olderJdk: Option[File] = sys.env.get("TESTKIT4S_TEST_JAVA_HOME").map(file)

lazy val olderJdkSettings = olderJdk.toSeq.flatMap { home =>
  Seq(
    Test / fork     := true,
    Test / javaHome := Some(home),
  )
}

lazy val sourceLevel = settingKey[String]("Scala -source level the build compiles against")

lazy val checkVulnerabilities = taskKey[Unit]("ask osv.dev about every dependency the published modules bring in")

lazy val publishedDependencies = Def.task {
  val modules = update.value.configuration(ConfigRef("runtime")).toSeq.flatMap(_.modules).filterNot(_.evicted).map(_.module)
  val own     = organization.value

  if ((publish / skip).value) Nil
  else modules.filterNot(_.organization == own).map(module => Vulnerabilities.Coordinates(s"${module.organization}:${module.name}", module.revision))
}

lazy val dockerHost = Test / envVars ++= sys.env.get("DOCKER_HOST").map("DOCKER_HOST" -> _).toMap

lazy val commonSettings = olderJdkSettings ++ Seq(
  organization           := "now.sendline",
  organizationName       := "Sendline",
  organizationHomepage   := Some(uri("https://oss.sendline.now/")),
  homepage               := Some(uri("https://oss.sendline.now/testkit4s/")),
  description            := "Real services for Scala 3 tests: one container per run, every runtime, every test framework",
  version                := "0.2.1",
  versionScheme          := Some("semver-spec"),
  scalaVersion           := Versions.scala3,
  parallelExecution      := true,
  publishMavenStyle      := true,
  Test / publishArtifact := false,
  licenses               := List(License.Apache2),
  pomIncludeRepository   := { _ => false },
  publishTo              := localStaging.value,
  scmInfo                := Some(
    ScmInfo(
      uri("https://github.com/sendline-now/testkit4s"),
      "git@github.com:sendline-now/testkit4s.git",
    )
  ),
  developers             := List(
    Developer(
      "shadowsmind",
      "Alexandr Oshlakov",
      "shadowsmind.dev@gmail.com",
      uri("https://github.com/shadowsmind"),
    )
  ),
  libraryDependencies ++= Dependencies.Testing.all,
  exportJars             := false,
  sourceLevel            := "3.9",
  scalacOptions ++= Seq(
    "-encoding",
    "UTF-8",
    "-java-output-version",
    "17",
    s"-source:${sourceLevel.value}",
    "-deprecation",
    "-feature",
    "-unchecked",
    "-Xcheck-macros",
    "-Wunused:all",
    "-Wvalue-discard",
    "-WunstableInlineAccessors",
    "-Wshadow:all",
    "-Winfer-union",
    "-Wimplausible-patterns",
    "-Wrecurse-with-default",
  ),
  scalacOptions ++= (if (sourceLevel.value == "future") Nil else Seq("-Werror", "-Wconf:msg=@nowarn annotation does not suppress any warnings:s")),
  credentials ++= Seq(Path.userHome / ".sbt" / "sonatype_credentials").filter(_.isFile).map(Credentials(_)),
  mimaPreviousArtifacts  := binaryCompatibleWith.map(version => organization.value %% moduleName.value % version),
)

lazy val unpublished = Seq(publish / skip := true, mimaPreviousArtifacts := Set.empty)

lazy val core = project
  .in(file("core"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-core"
  )

lazy val testcontainers = project
  .in(file("testcontainers"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-testcontainers",
    libraryDependencies += Dependencies.Docker.testcontainers,
  )
  .dependsOn(core)

lazy val cats = project
  .in(file("runtime/cats"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-cats",
    libraryDependencies ++= Seq(
      Dependencies.Cats.catsEffect3Kernel,
      Dependencies.Cats.catsEffect3        % Test,
      Dependencies.Cats.catsEffect3Testing % Test,
    ),
  )
  .dependsOn(core)

lazy val zio = project
  .in(file("runtime/zio"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-zio",
    libraryDependencies += Dependencies.Zio.zio,
  )
  .dependsOn(core)

lazy val kyo = project
  .in(file("runtime/kyo"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-kyo",
    libraryDependencies += Dependencies.Kyo.kyoCore,
  )
  .dependsOn(core)

lazy val rapid = project
  .in(file("runtime/rapid"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-rapid",
    libraryDependencies ++= Seq(Dependencies.Rapid.rapidCore, Dependencies.Rapid.rapidTest % Test),
  )
  .dependsOn(core)

lazy val ox = project
  .in(file("runtime/ox"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-ox",
    libraryDependencies += Dependencies.Ox.oxCore,
  )
  .dependsOn(core)

lazy val runtime = project
  .in(file("runtime"))
  .settings(commonSettings)
  .settings(unpublished)
  .aggregate(
    cats,
    zio,
    kyo,
    rapid,
    ox,
  )

lazy val scalatest = project
  .in(file("framework/scalatest"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-scalatest",
    libraryDependencies += Dependencies.Frameworks.scalatest,
  )
  .dependsOn(core)

lazy val munit = project
  .in(file("framework/munit"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-munit",
    libraryDependencies += Dependencies.Frameworks.munit,
  )
  .dependsOn(core)

lazy val weaver = project
  .in(file("framework/weaver"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-weaver",
    libraryDependencies ++= Seq(Dependencies.Frameworks.weaver, Dependencies.Cats.catsEffect3),
  )
  .dependsOn(cats)

lazy val zioTest = project
  .in(file("framework/zio-test"))
  .settings(commonSettings)
  .settings(
    name := "testkit4s-zio-test",
    libraryDependencies ++= Seq(Dependencies.Zio.zioTest, Dependencies.Zio.zioTestSbt % Test),
  )
  .dependsOn(zio)

lazy val framework = project
  .in(file("framework"))
  .settings(commonSettings)
  .settings(unpublished)
  .aggregate(
    scalatest,
    munit,
    weaver,
    zioTest,
  )

lazy val it = project
  .in(file("it"))
  .settings(commonSettings)
  .settings(
    name                  := "testkit4s-it",
    publish / skip        := true,
    mimaPreviousArtifacts := Set.empty,
    Test / fork           := true,
    parallelExecution     := false,
    dockerHost,
    libraryDependencies ++= Seq(
      Dependencies.Clients.mongoSync       % Test,
      Dependencies.Cats.catsEffect3        % Test,
      Dependencies.Cats.catsEffect3Testing % Test,
      Dependencies.Rapid.rapidTest         % Test,
      Dependencies.Zio.zioTestSbt          % Test,
    ),
    libraryDependencies ++= Dependencies.TestcontainersScala.all.map(_ % Test),
  )
  .dependsOn(
    testcontainers,
    cats,
    zio,
    kyo,
    rapid,
    ox,
    scalatest,
    munit,
    weaver,
    zioTest,
  )

lazy val root = project
  .in(file("."))
  .settings(commonSettings)
  .settings(
    name                  := "testkit4s",
    publish / skip        := true,
    mimaPreviousArtifacts := Set.empty,
    checkVulnerabilities  := Def.uncached {
      val artifacts = publishedDependencies.all(ScopeFilter(inAggregates(ThisProject))).value.flatten.distinct
      val found     = Vulnerabilities.of(artifacts)

      found.foreach { case (artifact, advisories) => streams.value.log.error(s"$artifact: ${advisories.mkString(", ")}") }
      if (found.nonEmpty) sys.error(s"${found.size} of ${artifacts.size} dependencies have known vulnerabilities")
      streams.value.log.info(s"${artifacts.size} dependencies, no known vulnerabilities")
    },
  )
  .aggregate(
    core,
    testcontainers,
    runtime,
    framework,
  )
