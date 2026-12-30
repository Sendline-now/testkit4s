package testkit4s

import org.scalatest.wordspec.AnyWordSpec
import org.scalatest.matchers.should.Matchers

final class NamesSpec extends AnyWordSpec, Matchers:

  "A unique name" should {

    "keep its prefix and add only lowercase letters, digits and an underscore, which every ready-made service takes as a name" in {
      Names.unique("orders") should fullyMatch regex "orders_[a-z0-9]{10}"
    }

    "differ from every other one" in {
      List.fill(1000)(Names.unique("orders")).distinct should have size 1000
    }
  }
