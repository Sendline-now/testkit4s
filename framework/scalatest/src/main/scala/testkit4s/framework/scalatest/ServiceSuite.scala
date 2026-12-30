package testkit4s.framework.scalatest

import scala.util.control.NonFatal
import scala.collection.mutable.ListBuffer

import org.scalatest.{Args, BeforeAndAfterAll, Status, Suite}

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

  abstract override def run(testName: Option[String], args: Args): Status =
    if args.runTestInNewInstance
    then
      acquireAll()
      val status =
        try super.run(testName, args)
        catch
          case failure: Throwable =>
            wanted.reverseIterator.foreach(held => releaseQuietly(held, failure))
            throw failure
      status.withAfterEffect(releaseAll())
    else super.run(testName, args)

  override protected def beforeAll(): Unit =
    acquireAll()
    super.beforeAll()

  override protected def afterAll(): Unit =
    try super.afterAll()
    finally releaseAll()

  private def acquireAll(): Unit =
    val started = ListBuffer.empty[Held[?]]
    try
      wanted.foreach { held =>
        held.acquire()
        started += held
      }
    catch
      case failure: Throwable =>
        started.reverseIterator.foreach(held => releaseQuietly(held, failure))
        throw failure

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
