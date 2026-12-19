package testkit4s.runtime.rapid

import rapid.Task

import testkit4s.{Lease, Lifetime, Service, Services}

extension [A](service: Service[A])

  def lease(lifetime: Lifetime = Lifetime.Run): Task[Lease[A]] = Task(Services.acquire(service, lifetime))

  def use[B](lifetime: Lifetime = Lifetime.Run)(f: A => Task[B]): Task[B] =
    lease(lifetime).flatMap(held => Task(held.value).flatMap(f).guarantee(Task(held.close())))
