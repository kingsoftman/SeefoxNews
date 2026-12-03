package com.hongtian.seefox

/**
 * 环境约定（固定，不要混用）：
 * - 测试环境 = https://seesun.eu.org（Windows 本机站点，dev 风味包）
 * - 正式环境 = https://seemoon.eu.org（线上 Linux 站点，prod 风味包）
 * 两个环境不互相兜底，避免测试流量打到正式站、或正式包指到测试站。
 * 由 build.gradle.kts 的 productFlavors 注入 BUILD_ENV 决定，不再看 debug/release。
 */
object EnvConfig {
    const val TEST_HOST = "https://seesun.eu.org"
    const val PROD_HOST = "https://seemoon.eu.org"

    val isTest: Boolean get() = BuildConfig.BUILD_ENV != "prod"
    val host: String get() = if (isTest) TEST_HOST else PROD_HOST
    val hostName: String get() = host.removePrefix("https://")

    /** 与当前环境互为「另一个」的域名，仅用于把外部数据里的旧域名改写成本环境域名 */
    val otherHostName: String get() = if (isTest) "seemoon.eu.org" else "seesun.eu.org"

    val newsJson: String get() = "$host/news.json"
}
