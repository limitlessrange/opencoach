package dev.garmincoach.mobile.settings

import platform.Foundation.NSUserDefaults

/** NSUserDefaults also reads launch arguments (`-serverUrl http://localhost:18381`), handy for the simulator. */
private class UserDefaultsStore : KeyValueStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    override fun keys(): Set<String> = defaults.dictionaryRepresentation().keys.filterIsInstance<String>().toSet()
    override fun get(key: String): String? = defaults.stringForKey(key)
    override fun set(key: String, value: String) = defaults.setObject(value, forKey = key)
}

actual fun platformStore(): KeyValueStore = UserDefaultsStore()
