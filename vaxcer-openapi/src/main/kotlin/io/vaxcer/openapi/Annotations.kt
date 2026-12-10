package io.vaxcer.openapi

import kotlin.reflect.KClass

/**
 * Describes a controller method in the OpenAPI document.
 * [tags] replace the default tag, which is the controller class name.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ApiOperation(
    val summary: String = "",
    val description: String = "",
    val tags: Array<String> = [],
)

/**
 * Documents a response of a controller method. Repeat it for each status.
 * [type] is the JSON body type. `Unit::class`, the default, documents a response without a body.
 * A response for the method's own status replaces the one generated from the return type.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@Repeatable
@MustBeDocumented
public annotation class ApiResponse(
    val status: Int,
    val description: String = "",
    val type: KClass<*> = Unit::class,
)

/**
 * Adds a description and an example to a schema, a property, or a handler parameter.
 * [example] is converted to the schema's type when it is an integer, number, or boolean, and is a string otherwise.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Schema(
    val description: String = "",
    val example: String = "",
)
