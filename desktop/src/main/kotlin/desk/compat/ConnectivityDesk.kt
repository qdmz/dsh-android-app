package android.net

/** 桌面没有系统网络回调：离线草稿改由「进会话 / 定时」重发（getSystemService 返回 null，共享代码自然跳过）。 */
class ConnectivityManager {
    open class NetworkCallback { open fun onAvailable(network: Network) {} open fun onLost(network: Network) {} }
    fun registerDefaultNetworkCallback(cb: NetworkCallback) {}
    fun unregisterNetworkCallback(cb: NetworkCallback) {}
}
class Network
