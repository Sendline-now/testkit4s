package testkit4s.testcontainers

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

final class OpenSearchSpec extends AnyWordSpec, Matchers:

  "The ready-made OpenSearch" should {

    "start one node without the security plugin, and wait until the cluster is at least yellow" in {
      val spec = OpenSearchContainer.default.spec

      spec.env should contain allOf ("discovery.type" -> "single-node", "DISABLE_SECURITY_PLUGIN" -> "true", "DISABLE_INSTALL_DEMO_CONFIG" -> "true")
      spec.readiness shouldBe Readiness.Http(9200, "/_cluster/health?wait_for_status=yellow&timeout=60s")
      spec.ports shouldBe List(9200)
    }

    "be another service with another image" in {
      OpenSearchContainer.default.key shouldBe OpenSearchContainer().key
      OpenSearchContainer.default.withImage("opensearchproject/opensearch:2.19.5").key should not be OpenSearchContainer.default.key
    }
  }
