package com.sellerorders.app.data

/*
 * Speicher-Schnittstellen. Die Android-App speichert auf dem Gerät,
 * die Website verschlüsselt auf dem Server.
 */

interface SettingsStorage {
    fun load(): AppSettings
    fun save(settings: AppSettings)
}

interface OrderCacheStorage {
    fun read(): CachedOrders?
    fun write(data: CachedOrders)
    fun clear()
}

interface MessageCacheStorage {
    fun read(): CachedMessages
    fun write(data: CachedMessages)
    fun clear()
}

interface PlentyStateStorage {
    fun read(): PlentyState
    fun write(state: PlentyState)
}

interface ArticleStorage {
    fun read(): ArticleData
    fun write(data: ArticleData)
}
