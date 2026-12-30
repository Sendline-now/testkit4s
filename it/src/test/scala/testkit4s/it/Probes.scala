package testkit4s.it

import java.io.File
import java.nio.file.Path
import java.nio.charset.StandardCharsets
import java.net.{InetSocketAddress, Socket, URI, URLClassLoader}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import scala.util.Using
import scala.concurrent.duration.*

import org.bson.Document
import com.mongodb.client.MongoClients
import org.testcontainers.DockerClientFactory

import testkit4s.testcontainers.{ClickHouse, Mongo, Valkey}

import scala.jdk.CollectionConverters.given

object Probes:

  def roundTrip(mongo: Mongo, value: String): String =
    Using.resource(MongoClients.create(mongo.uri)) { client =>
      val collection = client.getDatabase("probes").getCollection("values")
      collection.insertOne(Document("value", value)): Unit
      collection.find(Document("value", value)).first().getString("value")
    }

  def commitTransaction(mongo: Mongo, value: String): Long =
    Using.resource(MongoClients.create(mongo.uri)) { client =>
      val collection = client.getDatabase("probes").getCollection("committed")
      collection.insertOne(Document("seed", true)): Unit
      Using.resource(client.startSession()) { session =>
        session.startTransaction()
        collection.insertOne(session, Document("value", value)): Unit
        session.commitTransaction()
      }
      collection.countDocuments(Document("value", value))
    }

  def selectOne(clickHouse: ClickHouse): String =
    val address = URI.create(s"${clickHouse.httpUrl}/?query=SELECT%201")
    val request = HttpRequest.newBuilder(address).header("X-ClickHouse-User", clickHouse.user).header("X-ClickHouse-Key", clickHouse.password).GET().build()
    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body.trim

  def enabledTestCommands(mongo: Mongo): Boolean =
    Using.resource(MongoClients.create(mongo.uri)) { client =>
      client.getDatabase("admin").runCommand(Document("getParameter", 1).append("enableTestCommands", 1)).get("enableTestCommands") == true
    }

  def ping(valkey: Valkey): String =
    Using.resource(Socket()) { socket =>
      socket.connect(InetSocketAddress(valkey.host, valkey.port), 5000)
      socket.getOutputStream.write("PING\r\n".getBytes(StandardCharsets.US_ASCII))
      socket.getOutputStream.flush()
      val reply = new Array[Byte](64)
      val read  = socket.getInputStream.read(reply)
      String(reply, 0, read, StandardCharsets.US_ASCII).trim
    }

  def runningContainers(service: String): Int =
    DockerClientFactory
      .instance()
      .client()
      .listContainersCmd()
      .withLabelFilter(Map("testkit4s.service" -> service, "org.testcontainers.sessionId" -> DockerClientFactory.SESSION_ID).asJava)
      .exec()
      .size

  def kill(containerId: String): Unit =
    val docker = DockerClientFactory.instance().client()
    docker.killContainerCmd(containerId).exec()
    eventually(require(docker.inspectContainerCmd(containerId).exec().getState.getRunning != java.lang.Boolean.TRUE, s"$containerId still runs"))

  def inAnotherJvm(main: String, environment: (String, String)*): String =
    val loaders   = Iterator.iterate(getClass.getClassLoader)(_.getParent).takeWhile(_ != null).collect { case loader: URLClassLoader => loader }
    val classPath = loaders.flatMap(_.getURLs).map(url => Path.of(url.toURI).toString).mkString(File.pathSeparator)
    val command   = ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString, "-cp", classPath, main).redirectErrorStream(true)
    environment.foreach((name, value) => command.environment.put(name, value): Unit)
    val process   = command.start()
    val said      = String(process.getInputStream.readAllBytes(), StandardCharsets.UTF_8)
    process.waitFor(): Unit
    said

  def threads(name: String): Int = Thread.getAllStackTraces.keySet.asScala.count(_.getName == name)

  def eventually(check: => Any): Unit =
    val deadline = 20.seconds.fromNow
    var passed   = false
    while !passed do
      try
        check: Unit
        passed = true
      catch
        case failure: Exception =>
          if deadline.isOverdue()
          then throw failure
          Thread.sleep(100)
