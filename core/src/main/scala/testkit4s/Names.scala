package testkit4s

import java.util.concurrent.ThreadLocalRandom

object Names:

  private val Alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
  private val Length   = 10

  def unique(prefix: String): String =
    val random = ThreadLocalRandom.current
    val suffix = String(Array.fill(Length)(Alphabet.charAt(random.nextInt(Alphabet.length))))
    s"${prefix}_$suffix"
