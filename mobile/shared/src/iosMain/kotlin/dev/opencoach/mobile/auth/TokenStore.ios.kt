package dev.opencoach.mobile.auth

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreate
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIDevice

/**
 * The session tokens in the iOS Keychain (ADR 0018 section 7, R11): one generic password per server address (the
 * account), readable after the first unlock, never synced or restored to another device. The service keeps the old name:
 * it is a storage key, and changing it signs everyone out (ADR 0039 section 2).
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class KeychainVault(private val service: String = "dev.garmincoach.app.session") : TokenVault {

    private fun dictionary(entries: List<Pair<Any?, Any?>>): CFDictionaryRef? = memScoped {
        val keys = allocArrayOf(entries.map { it.first as kotlinx.cinterop.COpaquePointer? })
        val values = allocArrayOf(entries.map { it.second as kotlinx.cinterop.COpaquePointer? })
        CFDictionaryCreate(kCFAllocatorDefault, keys.reinterpret(), values.reinterpret(), entries.size.toLong(), kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
    }

    /** The identifying part of a query; the bridged objects in it are released by [use]. */
    private class Query(val entries: MutableList<Pair<Any?, Any?>>, val owned: MutableList<Any?>)

    private fun query(account: String): Query {
        val svc = CFBridgingRetain(service)
        val acc = CFBridgingRetain(account)
        return Query(mutableListOf(kSecClass to kSecClassGenericPassword, kSecAttrService to svc, kSecAttrAccount to acc), mutableListOf(svc, acc))
    }

    private inline fun <T> Query.use(block: (CFDictionaryRef?) -> T): T {
        val dict = dictionary(entries)
        try {
            return block(dict)
        } finally {
            if (dict != null) CFRelease(dict)
            owned.forEach { if (it != null) CFRelease(it as kotlinx.cinterop.COpaquePointer) }
        }
    }

    override fun read(account: String): VaultRead {
        val q = query(account)
        q.entries += kSecReturnData to kCFBooleanTrue
        q.entries += kSecMatchLimit to kSecMatchLimitOne
        return q.use { dict ->
            memScoped {
                val result = alloc<CFTypeRefVar>()
                when (SecItemCopyMatching(dict, result.ptr)) {
                    errSecSuccess -> {
                        val data = CFBridgingRelease(result.value) as? NSData
                        val text = data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }
                        if (text != null) VaultRead.Found(text) else VaultRead.Unknown
                    }
                    errSecItemNotFound -> VaultRead.NotFound
                    else -> VaultRead.Unknown
                }
            }
        }
    }

    override fun write(account: String, token: String): Boolean {
        val data = NSString.create(string = token).dataUsingEncoding(NSUTF8StringEncoding) ?: return false
        val dataRef = CFBridgingRetain(data)
        val update = Query(mutableListOf(kSecValueData to dataRef), mutableListOf(dataRef))
        val q = query(account)
        val updated = q.use { dict -> update.use { attrs -> SecItemUpdate(dict, attrs) } }
        if (updated == errSecSuccess) return true
        if (updated != errSecItemNotFound) return false
        val add = query(account)
        val dataRef2 = CFBridgingRetain(data)
        add.owned += dataRef2
        add.entries += kSecValueData to dataRef2
        add.entries += kSecAttrAccessible to kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return add.use { dict -> SecItemAdd(dict, null) == errSecSuccess }
    }

    override fun delete(account: String) {
        val q = query(account)
        q.use { dict -> SecItemDelete(dict) }
    }
}

actual fun platformTokenStore(): TokenStore = VaultTokenStore(KeychainVault())

actual fun deviceLabel(): String {
    val device = UIDevice.currentDevice
    return truncateLabel(device.name.trim().ifEmpty { device.model })
}
