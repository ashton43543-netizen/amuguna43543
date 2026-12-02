package com.amuguna.applock

/**
 * 지금 잠금이 풀려 있는 앱. 다른 앱으로 넘어가거나 화면이 꺼지면 다시 잠겨요.
 * 접근성 서비스와 잠금 화면이 같은 프로세스에서 함께 써요.
 */
object LockState {
    @Volatile
    var unlockedPackage: String? = null
}
