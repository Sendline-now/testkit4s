package testkit4s.testcontainers

trait StartedContainer:
  def id: String
  def host: String
  def port(exposed: Int): Int
  def exec(command: String*): Exec
  def logs: String

final case class Exec(exitCode: Int, stdout: String, stderr: String):
  def succeeded: Boolean = exitCode == 0
