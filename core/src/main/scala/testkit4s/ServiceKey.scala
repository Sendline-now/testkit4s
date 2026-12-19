package testkit4s

opaque type ServiceKey = String

object ServiceKey:

  def apply(value: String): ServiceKey = value

  extension (key: ServiceKey) inline def value: String = key
