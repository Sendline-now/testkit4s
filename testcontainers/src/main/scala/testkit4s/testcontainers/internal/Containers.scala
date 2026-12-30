package testkit4s.testcontainers.internal

import java.time.Duration
import java.util.concurrent.{CompletableFuture, ExecutionException, TimeUnit, TimeoutException}

import scala.util.control.NonFatal
import scala.concurrent.duration.FiniteDuration

import org.testcontainers.DockerClientFactory
import org.testcontainers.utility.DockerImageName
import com.github.dockerjava.api.exception.NotFoundException
import org.testcontainers.containers.{ContainerLaunchException, GenericContainer}
import org.testcontainers.containers.wait.strategy.{Wait, WaitStrategy, WaitStrategyTarget}

import testkit4s.{Running, ServiceUnavailable}
import testkit4s.testcontainers.{ContainerSpec, Exec, Readiness, StartedContainer}

import scala.jdk.CollectionConverters.given

private[testcontainers] object Containers:

  private val Wrappers   = List("Container startup failed", "Retry limit hit", "Could not create/start container", "Can't get Docker image", "Timeout waiting for result")
  private val NoDocker   = "Could not find a valid Docker environment"
  private val LogTimeout = "Timed out waiting for log output"
  private val LogLines   = 20
  private val ExitPoll   = Duration.ofMillis(250)

  final class Box(image: DockerImageName) extends GenericContainer[Box](image):

    @volatile private var ready                     = false
    @volatile private var lastWords: Option[String] = None

    def markReady(): Unit = ready = true

    def failWhenItExits(): Unit = waitingFor(WhileRunning(getWaitStrategy)): Unit

    def logsOfFailure: Option[String] = lastWords

    def alive: Boolean =
      try java.lang.Boolean.TRUE == getCurrentContainerInfo.getState.getRunning
      catch
        case _: NotFoundException => false
        case NonFatal(_)          => true

    def obituary: Option[String] =
      try
        val state = getCurrentContainerInfo.getState
        Option.when(java.lang.Boolean.TRUE != state.getRunning) {
          val memory = if java.lang.Boolean.TRUE == state.getOOMKilled then ", killed for using more memory than it may" else ""
          s"exited with code ${state.getExitCodeLong}$memory${lastLines(Some(getLogs))}"
        }
      catch
        case _: NotFoundException => Some("its container is gone")
        case NonFatal(_)          => None

    override def stop(): Unit =
      if !ready && getContainerId != null
      then
        lastWords =
          try Some(getLogs)
          catch case NonFatal(_) => None
      super.stop()

  final class WhileRunning(ready: WaitStrategy) extends WaitStrategy:

    def withStartupTimeout(timeout: Duration): WaitStrategy = WhileRunning(ready.withStartupTimeout(timeout))

    def waitUntilReady(target: WaitStrategyTarget): Unit =
      val outcome         = CompletableFuture[Unit]()
      val waits: Runnable = () =>
        try
          ready.waitUntilReady(target)
          outcome.complete(()): Unit
        catch case failure: Throwable => outcome.completeExceptionally(failure): Unit
      val waiting         = Thread(waits, "testkit4s-readiness")
      waiting.setDaemon(true)
      waiting.start()
      var gone            = 0
      try
        while !settled(outcome) do
          gone = if target.isRunning then 0 else gone + 1
          if gone == 2 && !outcome.isDone
          then throw ContainerLaunchException("The container exited before it was ready")
      finally
        if !outcome.isDone
        then waiting.interrupt()
    end waitUntilReady

    private def settled(outcome: CompletableFuture[Unit]): Boolean =
      try
        outcome.get(ExitPoll.toMillis, TimeUnit.MILLISECONDS)
        true
      catch
        case _: TimeoutException         => false
        case failure: ExecutionException => throw failure.getCause

  end WhileRunning

  final class LinesMatching(pattern: String, times: Int, timeout: Duration) extends WaitStrategy:

    private val lines = Wait.forLogMessage(s".*(?:$pattern).*", times).withStartupTimeout(timeout)

    def withStartupTimeout(other: Duration): WaitStrategy = LinesMatching(pattern, times, other)

    def waitUntilReady(target: WaitStrategyTarget): Unit =
      try lines.waitUntilReady(target)
      catch
        case failure: ContainerLaunchException if Option(failure.getMessage).exists(_.startsWith(LogTimeout)) =>
          val few = if times == 1 then "no line" else s"fewer than $times lines"
          throw ContainerLaunchException(s"$few of its log matched '$pattern' within ${FiniteDuration(timeout.toNanos, TimeUnit.NANOSECONDS).toCoarsest}", failure)

  def start[A](service: String, spec: ContainerSpec, configure: GenericContainer[?] => Any)(prepare: StartedContainer => A): Running[A] =
    requireDocker(service, dockerFailure)
    val box      = configured(service, spec, configure)
    try box.start()
    catch
      case failure: Throwable =>
        val stopping = stopped(box)
        val thrown   = if NonFatal(failure) then ServiceUnavailable(service, reason(spec.image, failure, box.logsOfFailure), Some(failure)) else failure
        stopping.foreach(thrown.addSuppressed)
        throw thrown
    box.markReady()
    val prepared =
      try prepare(started(box))
      catch
        case failure: Throwable =>
          stopped(box).foreach(failure.addSuppressed)
          throw failure
    new Running[A]:
      val value: A                = prepared
      override def alive: Boolean = box.alive
      def stop(): Unit            =
        box.obituary.foreach(how => Console.err.println(s"testkit4s: $service stopped by itself during the run: ${spec.image} $how"))
        box.stop()
  end start

  def reason(image: String, failure: Throwable, logs: Option[String]): String = s"$image did not start: ${why(failure)}${lastLines(logs)}"

  def why(failure: Throwable): String =
    val messages = Iterator.iterate(failure)(_.getCause).takeWhile(_ != null).take(16).flatMap(cause => Option(cause.getMessage)).toList
    messages.find(message => !Wrappers.exists(message.startsWith)).orElse(messages.lastOption).getOrElse(failure.getClass.getName).strip

  def lastLines(logs: Option[String]): String =
    logs.map(_.linesIterator.map(_.stripTrailing).filter(_.nonEmpty).toList.takeRight(LogLines)) match
      case None        => ""
      case Some(Nil)   => "\nThe container logged nothing."
      case Some(lines) => lines.mkString("\nThe container's last lines:\n  ", "\n  ", "")

  def configured(service: String, spec: ContainerSpec, configure: GenericContainer[?] => Any = _ => ()): Box =
    val box = Box(DockerImageName.parse(spec.image))
    box.withExposedPorts(spec.ports.map(Integer.valueOf)*): Unit
    box.withEnv(spec.env.asJava): Unit
    box.withLabels(Map("testkit4s.service" -> service).asJava): Unit
    if spec.command.nonEmpty
    then box.withCommand(spec.command*): Unit
    box.waitingFor(waitStrategy(spec.readiness).withStartupTimeout(Duration.ofMillis(spec.startupTimeout.toMillis))): Unit
    configure(box): Unit
    box.failWhenItExits()
    box

  def waitStrategy(readiness: Readiness): WaitStrategy =
    readiness match
      case Readiness.Ports                    => Wait.forListeningPort()
      case Readiness.LogLine(pattern, times)  => LinesMatching(pattern, times, Duration.ofMinutes(1))
      case Readiness.Http(port, path, status) => Wait.forHttp(path).forPort(port).forStatusCode(status)
      case Readiness.Command(shell)           => Wait.forSuccessfulCommand(shell)

  def dockerFailure: Option[Throwable] =
    try
      DockerClientFactory.instance().client(): Unit
      None
    catch case NonFatal(failure) => Some(failure)

  def requireDocker(service: String, failure: Option[Throwable]): Unit =
    failure.foreach { cause =>
      val absent = Option(cause.getMessage).exists(_.startsWith(NoDocker))
      val reason =
        if absent then "Docker is not reachable; start it, or set DOCKER_HOST to the address it listens on" else s"Testcontainers could not use Docker: ${why(cause)}"
      throw ServiceUnavailable(service, reason, Some(cause))
    }

  private def stopped(box: Box): Option[Throwable] =
    val interrupted = Thread.interrupted()
    try
      box.stop()
      None
    catch case NonFatal(failure) => Some(failure)
    finally
      if interrupted
      then Thread.currentThread.interrupt()

  private def started(box: Box): StartedContainer =
    new StartedContainer:
      def id: String                   = box.getContainerId
      def host: String                 = box.getHost
      def port(exposed: Int): Int      = box.getMappedPort(exposed)
      def logs: String                 = box.getLogs
      def exec(command: String*): Exec =
        val result = box.execInContainer(command*)
        Exec(result.getExitCode, result.getStdout, result.getStderr)
