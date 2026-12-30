package testkit4s

import testkit4s.internal.Registry

trait Service[+A]:
  def name: String
  def key: ServiceKey = ServiceKey(name)
  def start(): Running[A]

  private[testkit4s] def acquireIn(registry: Registry, lifetime: Lifetime): Lease[A] = registry.hold(this, lifetime)

object Service:

  def apply[A](serviceName: String)(starting: => Running[A]): Service[A] = apply(serviceName, serviceName)(starting)

  def apply[A](serviceName: String, serviceKey: String)(starting: => Running[A]): Service[A] =
    new Service[A]:
      val name: String             = serviceName
      override val key: ServiceKey = ServiceKey(serviceKey)
      def start(): Running[A]      = starting

  extension [A](service: Service[A])

    def map[B](f: A => B): Service[B] = Mapped(service, f)

    def orExternal(variable: String, environment: Environment = Environment.system)(read: String => A): Service[A] =
      External(service, variable, environment, read)

    def instance(label: String): Service[A] = Instance(service, label)

    def acquire(lifetime: Lifetime = Lifetime.Run): Lease[A] = Services.acquire(service, lifetime)

  private final class Instance[A](source: Service[A], label: String) extends Service[A]:
    def name: String             = s"${source.name} ($label)"
    override def key: ServiceKey = ServiceKey(s"${source.key.value} ($label)")
    def start(): Running[A]      = source.start()

  private final class Mapped[A, B](source: Service[A], f: A => B) extends Service[B]:
    def name: String             = source.name
    override def key: ServiceKey = source.key

    def start(): Running[B] =
      val running = source.start()
      val mapped  =
        try f(running.value)
        catch
          case failure: Throwable =>
            running.stop()
            throw failure
      new Running[B]:
        val value: B                = mapped
        def stop(): Unit            = running.stop()
        override def alive: Boolean = running.alive

    override private[testkit4s] def acquireIn(registry: Registry, lifetime: Lifetime): Lease[B] = source.acquireIn(registry, lifetime).map(f)

  private final class External[A](fallback: Service[A], variable: String, environment: Environment, read: String => A) extends Service[A]:
    def name: String             = fallback.name
    override def key: ServiceKey = fallback.key

    def start(): Running[A] =
      environment.get(variable) match
        case Some(value) => Running(readValue(value))(())
        case None        => fallback.start()

    override private[testkit4s] def acquireIn(registry: Registry, lifetime: Lifetime): Lease[A] =
      environment.get(variable) match
        case Some(value) => Lease.unmanaged(readValue(value))
        case None        =>
          try fallback.acquireIn(registry, lifetime)
          catch
            case unavailable: ServiceUnavailable =>
              val (why, more) = unavailable.reason.span(_ != '\n')
              val reason      = s"$why\nOr set $variable to use one that is already running.$more"
              throw ServiceUnavailable(unavailable.service, reason, Option(unavailable.getCause))

    private def readValue(value: String): A =
      try read(value)
      catch
        case failure: Exception =>
          throw ServiceUnavailable(name, s"$variable does not name a usable $name: ${failure.getMessage}", Some(failure))
  end External
