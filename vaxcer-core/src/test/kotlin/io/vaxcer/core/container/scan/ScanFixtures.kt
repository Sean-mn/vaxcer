package io.vaxcer.core.container.scan

import io.vaxcer.core.Component
import io.vaxcer.core.Repository
import io.vaxcer.core.Service

interface Greeter {
    fun greet(): String
}

@Repository
class GreetingRepository {
    fun template() = "hello %s"
}

@Service
class GreetingService(private val repository: GreetingRepository) : Greeter {
    override fun greet() = repository.template().format("vaxcer")
}

@Component(name = "customNamed")
class Named

abstract class NotABean

class Outer {
    @Component
    class NestedComponent
}

@Component
object SingletonObject
