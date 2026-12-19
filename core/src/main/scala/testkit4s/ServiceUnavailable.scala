package testkit4s

final class ServiceUnavailable(val service: String, val reason: String, cause: Option[Throwable] = None)
    extends RuntimeException(s"$service is unavailable: $reason", cause.orNull)

object ServiceUnavailable:

  def of(service: String, cause: Throwable): ServiceUnavailable =
    cause match
      case unavailable: ServiceUnavailable => unavailable
      case other                           => ServiceUnavailable(service, Option(other.getMessage).getOrElse(other.getClass.getName), Some(other))
