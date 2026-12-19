package testkit4s

import java.util.concurrent.atomic.AtomicBoolean

final class Lease[+A] private (val value: A, release: () => Unit) extends AutoCloseable:

  private val closed = AtomicBoolean(false)

  def isClosed: Boolean = closed.get

  def close(): Unit =
    if closed.compareAndSet(false, true)
    then release()

  def map[B](f: A => B): Lease[B] =
    val mapped =
      try f(value)
      catch
        case failure: Throwable =>
          close()
          throw failure
    Lease(mapped, () => close())

object Lease:

  def apply[A](value: A, release: () => Unit): Lease[A] = new Lease(value, release)

  def unmanaged[A](value: A): Lease[A] = new Lease(value, () => ())
