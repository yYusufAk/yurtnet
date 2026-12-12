package io.github.yyusufak.yurtnet.data

/** A saved portal login. [toString] never exposes the credentials. */
data class Profile(val id: String, val alias: String, val tc: String, val password: String) {
    override fun toString(): String = "Profile(id=$id, alias=$alias)"
}
