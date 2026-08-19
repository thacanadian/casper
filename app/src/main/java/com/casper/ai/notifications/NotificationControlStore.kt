package com.casper.ai.notifications

import com.casper.ai.services.CasperNotificationListener

object NotificationControlStore {
    @Volatile
    var service: CasperNotificationListener? = null
        internal set
}
