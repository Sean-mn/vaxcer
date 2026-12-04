package io.vaxcer.it.m7

import io.vaxcer.core.Repository
import io.vaxcer.core.Service
import io.vaxcer.data.DatabaseClient
import io.vaxcer.redis.RedisOperations
import io.vaxcer.web.annotation.GetMapping
import io.vaxcer.web.annotation.PathVariable
import io.vaxcer.web.annotation.PostMapping
import io.vaxcer.web.annotation.RequestBody
import io.vaxcer.web.annotation.RequestMapping
import io.vaxcer.web.annotation.ResponseStatus
import io.vaxcer.web.annotation.RestController
import io.vaxcer.web.error.ResponseStatusException
import io.vaxcer.web.http.HttpStatus
import tools.jackson.databind.json.JsonMapper
import kotlin.time.Duration.Companion.minutes

class M7App

data class Product(val id: Long, val name: String, val price: Long, val stock: Int)
data class CreateProduct(val name: String, val price: Long, val stock: Int)
data class Order(val productId: Long, val quantity: Int)

@Repository
class ProductRepository(private val db: DatabaseClient) {
    suspend fun insert(req: CreateProduct): Long =
        db.sql("insert into products (name, price, stock) values (:name, :price, :stock)")
            .bind("name", req.name).bind("price", req.price).bind("stock", req.stock)
            .executeReturningKey()

    suspend fun find(id: Long): Product? =
        db.sql("select * from products where id = :id").bind("id", id).mapTo<Product>().oneOrNull()

    suspend fun decreaseStock(id: Long, quantity: Int): Boolean =
        db.sql("update products set stock = stock - :q where id = :id and stock >= :q")
            .bind("q", quantity).bind("id", id).execute() == 1L

    suspend fun recordOrder(id: Long, quantity: Int) {
        db.sql("insert into orders (product_id, quantity) values (:id, :q)").bind("id", id).bind("q", quantity).execute()
    }
}

@Service
class ProductService(
    private val db: DatabaseClient,
    private val products: ProductRepository,
    private val redis: RedisOperations,
    private val json: JsonMapper,
) {
    suspend fun create(req: CreateProduct): Product = db.transactional {
        val id = products.insert(req)
        products.find(id)!!
    }

    /** Redis 캐시를 먼저 보고, 없으면 DB 에서 읽어 캐시한다. */
    suspend fun get(id: Long): Pair<Product, Boolean> {
        redis.get(cacheKey(id))?.let { return json.readValue(it, Product::class.java) to true }
        val product = products.find(id) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "product $id 가 없습니다")
        redis.set(cacheKey(id), json.writeValueAsString(product), ttl = 5.minutes)
        return product to false
    }

    /** 재고 차감과 주문 기록을 한 트랜잭션으로. 재고가 모자라면 둘 다 롤백된다. */
    suspend fun order(order: Order): Product {
        db.transactional {
            products.recordOrder(order.productId, order.quantity)
            if (!products.decreaseStock(order.productId, order.quantity)) {
                throw ResponseStatusException(HttpStatus.CONFLICT, "재고가 부족합니다")
            }
        }
        redis.delete(cacheKey(order.productId))
        return products.find(order.productId)!!
    }

    private fun cacheKey(id: Long) = "product:$id"
}

@RestController
@RequestMapping("/products")
class ProductController(private val service: ProductService, private val db: DatabaseClient) {
    @PostMapping
    @ResponseStatus(201)
    suspend fun create(@RequestBody req: CreateProduct): Product = service.create(req)

    @GetMapping("/{id}")
    suspend fun get(@PathVariable id: Long): Map<String, Any> {
        val (product, cached) = service.get(id)
        return mapOf("product" to product, "cached" to cached)
    }

    @PostMapping("/orders")
    suspend fun order(@RequestBody order: Order): Product = service.order(order)

    @GetMapping("/orders/count")
    suspend fun orderCount(): Long = db.sql("select count(*) from orders").mapTo<Long>().one()
}
