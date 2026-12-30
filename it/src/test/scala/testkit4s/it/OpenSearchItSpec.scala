package testkit4s.it

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

import testkit4s.Lifetime
import testkit4s.framework.scalatest.ServiceSuite
import testkit4s.testcontainers.OpenSearchContainer

final class OpenSearchItSpec extends AnyWordSpec, Matchers, ServiceSuite:

  private val openSearch = service(OpenSearchContainer.default, Lifetime.Suite)
  private val http       = HttpClient.newHttpClient()

  private def send(request: HttpRequest.Builder): String = http.send(request.build(), HttpResponse.BodyHandlers.ofString()).body

  "The ready-made OpenSearch" should {

    "keep a document that is indexed over plain HTTP, without a login" in {
      val document = HttpRequest.newBuilder(URI.create(s"${openSearch().url}/probes/_doc/1?refresh=true")).header("Content-Type", "application/json")

      send(document.PUT(HttpRequest.BodyPublishers.ofString("""{"value":"testkit4s"}"""))) should include(""""result":"created"""")
      send(HttpRequest.newBuilder(URI.create(s"${openSearch().url}/probes/_doc/1")).GET()) should include(""""value":"testkit4s"""")
    }
  }
