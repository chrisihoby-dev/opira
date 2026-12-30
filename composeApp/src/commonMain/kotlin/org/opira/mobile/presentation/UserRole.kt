package org.opira.mobile.presentation

import org.opira.user.domain.core.User

private const val ADMIN_ROLE = "admin"

fun User.isAdmin(): Boolean = roles.any { it.equals(ADMIN_ROLE, ignoreCase = true) }

/** The role as the web app names it, whatever the order of the roles. */
fun User.roleLabel(): String = if (isAdmin()) "Admin" else "Member"
