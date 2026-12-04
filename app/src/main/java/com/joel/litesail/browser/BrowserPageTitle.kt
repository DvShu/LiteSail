package com.joel.litesail.browser

internal fun sanitizePageTitle(title: String?): String? =
    title?.filterNot(Char::isISOControl)?.trim()?.takeIf(String::isNotEmpty)
