package com.obshelper.mobile.model

/** 角色只升不降：viewer < operator < admin（与 PC 端 MobileRoles 一致）。 */
object Roles {
    const val Viewer = "viewer"
    const val Operator = "operator"
    const val Admin = "admin"

    fun level(role: String?): Int = when (role?.trim()?.lowercase()) {
        Admin -> 2
        Operator -> 1
        else -> 0
    }

    fun allows(actual: String?, required: String): Boolean = level(actual) >= level(required)

    fun label(role: String?): String = when (role?.trim()?.lowercase()) {
        Admin -> Admin
        Operator -> Operator
        else -> Viewer
    }
}
