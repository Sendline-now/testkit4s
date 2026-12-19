package testkit4s.it

import java.nio.charset.StandardCharsets
import java.net.{InetSocketAddress, Socket, URI}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import scala.util.Using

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
    val request = HttpRequest.newBuilder(URI.create(s"${clickHouse.httpUrl}/?query=SELECT%201")).GET().build()
    HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body.trim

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
