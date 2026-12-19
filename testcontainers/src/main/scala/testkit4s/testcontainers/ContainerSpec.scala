package testkit4s.testcontainers

import scala.concurrent.duration.*

final case class ContainerSpec(
    image: String,
    ports: List[Int] = Nil,
    env: Map[String, String] = Map.empty,
    command: List[String] = Nil,
    readiness: Readiness = Readiness.Ports,
    startupTimeout: FiniteDuration = 2.minutes,
):

  def withPorts(more: Int*): ContainerSpec = copy(ports = ports ++ more)

  def withEnv(pairs: (String, String)*): ContainerSpec = copy(env = env ++ pairs)

  def withCommand(parts: String*): ContainerSpec = copy(command = parts.toList)

  def readyWhen(condition: Readiness): ContainerSpec = copy(readiness = condition)

  def withStartupTimeout(timeout: FiniteDuration): ContainerSpec = copy(startupTimeout = timeout)
