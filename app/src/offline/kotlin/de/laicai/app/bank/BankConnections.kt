package de.laicai.app.bank

import android.content.Context

object BankConnections {
    /** This flavor has no internet permission, so there is nothing to connect with. */
    @Suppress("UNUSED_PARAMETER")
    fun create(context: Context): BankConnection? = null
}
