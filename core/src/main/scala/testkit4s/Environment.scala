package testkit4s

trait Environment:
  def get(variable: String): Option[String]

object Environment:

  val system: Environment = variable => sys.env.get(variable).map(_.trim).filter(_.nonEmpty)

  def of(values: (String, String)*): Environment =
    val known = values.toMap
    variable => known.get(variable).map(_.trim).filter(_.nonEmpty)
