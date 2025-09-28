#ifndef TUN2SOCKS_BRIDGE_H
#define TUN2SOCKS_BRIDGE_H

#include <jni.h>

extern "C" {


[[maybe_unused]] [[maybe_unused]] JNIEXPORT void JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_startTun2Socks(JNIEnv *, jobject,jint tunFd,
                                                                         jstring proxyHost,
                                                                         jint proxyPort,
                                                                         jstring proxyType,
                                                                         jstring proxyUser,
                                                                         jstring proxyPass);

[[maybe_unused]] JNIEXPORT void JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_stopTun2Socks(JNIEnv *, jobject);


[[maybe_unused]] JNIEXPORT jlongArray JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_getStats(
        JNIEnv *env,
        jobject instance
);


}


#endif
