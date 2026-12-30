package testkit4s.it

import java.net.URI
import java.util.Base64
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.Lifetime
import testkit4s.testcontainers.SurrealContainer
import testkit4s.framework.scalatest.ServiceSuite

final class SurrealItSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val surreal = service(SurrealContainer.default, Lifetime.Suite)

  "The ready-made SurrealDB" should {

    "answer a query over HTTP to the root user it hands over" in {
      val login   = Base64.getEncoder.encodeToString(s"${surreal().user}:${surreal().password}".getBytes)
      val request = HttpRequest
        .newBuilder(URI.create(s"${surreal().httpUrl}/sql"))
        .header("Accept", "application/json")
        .header("Authorization", s"Basic $login")
        .POST(HttpRequest.BodyPublishers.ofString("RETURN 40 + 2;"))
        .build()

      val answer = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

      answer.statusCode shouldBe 200
      answer.body should include(""""result":42""")
    }
  }
