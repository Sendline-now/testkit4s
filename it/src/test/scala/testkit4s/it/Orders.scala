package testkit4s.it

import scala.util.Using

import org.bson.Document
import com.mongodb.client.{MongoClients, MongoCollection}

final class Orders(uri: String, database: String = "test"):

  def add(id: Int, customer: String): Unit =
    using(_.insertOne(Document("_id", id).append("customer", customer)): Unit)

  def customer(id: Int): String =
    using(_.find(Document("_id", id)).first().getString("customer"))

  def count: Long = using(_.countDocuments())

  private def using[A](f: MongoCollection[Document] => A): A =
    Using.resource(MongoClients.create(uri))(client => f(client.getDatabase(database).getCollection("orders")))
