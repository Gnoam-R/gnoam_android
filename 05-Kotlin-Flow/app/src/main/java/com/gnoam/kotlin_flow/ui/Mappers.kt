package com.gnoam.kotlin_flow.ui

import com.gnoam.kotlin_flow.api.ApiUser
import com.gnoam.kotlin_flow.data.local.entity.User

fun ApiUser.toEntity() = User(id = id, name = name, email = email, avatar = avatar)

fun User.toApiUser() = ApiUser(id = id, name = name.orEmpty(), email = email.orEmpty(), avatar = avatar.orEmpty())
