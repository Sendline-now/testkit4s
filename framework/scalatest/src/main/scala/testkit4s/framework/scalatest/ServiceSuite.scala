package testkit4s.framework.scalatest

import scala.util.control.NonFatal
import scala.collection.mutable.ListBuffer

import org.scalatest.{BeforeAndAfterAll, Suite}

import testkit4s.{Lifetime, Service}

trait ServiceSuite extends BeforeAndAfterAll:
  this: Suite =>

  private val wanted = ListBuffer.empty[Held[?]]

  protected def service[A](wanting: Service[A], lifetime: Lifetime = Lifetime.Run): Held[A] =
    val held = Held(wanting, lifetime)
    wanted += held
    held

  protected def lazyService[A](wanting: Service[A], lifetime: Lifetime = Lifetime.Run): Held[A] =
    val held = Held(wanting, lifetime).onFirstRead()
    wanted += held
    held

  override protected def beforeAll(): Unit =
    val started = ListBuffer.empty[Held[?]]
    try
      wanted.foreach { held =>
        held.acquire()
        started += held
      }
    catch
      case NonFatal(failure) =>
        started.reverseIterator.foreach(held => releaseQuietly(held, failure))
        throw failure
    super.beforeAll()

  override protected def afterAll(): Unit =
    try super.afterAll()
    finally releaseAll()

  private def releaseAll(): Unit =
    val failures = wanted.reverseIterator.flatMap { held =>
      try
        held.release()
        None
      catch case NonFatal(failure) => Some(failure)
    }.toList
    failures.headOption.foreach { first =>
      failures.drop(1).foreach(first.addSuppressed)
      throw first
    }

  private def releaseQuietly(held: Held[?], failure: Throwable): Unit =
    try held.release()
    catch case NonFatal(other) => failure.addSuppressed(other)
