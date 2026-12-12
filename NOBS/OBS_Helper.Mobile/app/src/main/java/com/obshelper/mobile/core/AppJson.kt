package com.obshelper.mobile.core

import kotlinx.serialization.json.Json

/**
 * 全局 JSON 配置。
 *
 * PC 端（MobileStateCore.JsonOptions）使用 camelCase 命名策略，这里保持同名同义，
 * 并忽略未知字段，方便协议向前兼容。
 */
val AppJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
}
