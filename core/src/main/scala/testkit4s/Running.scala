package testkit4s

trait Running[+A]:
  def value: A
  def stop(): Unit
  def alive: Boolean = true

object Running:

  def apply[A](held: A)(release: => Unit): Running[A] =
    new Running[A]:
      val value: A     = held
      def stop(): Unit = release
