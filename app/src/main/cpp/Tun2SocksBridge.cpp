#include <jni.h>
#include <android/log.h> // For LOGI macros
#include <string>
#include <netdb.h>
#include <thread>
#include <atomic> // For std::atomic<bool>
#include <unistd.h> // For close(), read()
#include <fcntl.h> // For fcntl(), O_NONBLOCK
#include <sys/socket.h> // For socket(), connect(), send(), recv()
#include <netinet/in.h> // For sockaddr_in, htons, ntohs, INADDR_ANY
#include <arpa/inet.h> // For inet_pton, inet_ntoa
#include <vector>
#include <cstring> // For memset, memcpy
#include <iostream> // For std::cout (will go to logcat via __android_log_print)
#include <chrono> // For std::this_thread::sleep_for
#include <random>

// #include <map> // For managing multiple SOCKS5 connections (placeholder, not fully implemented in current sample)
#include <map>
#include <memory>

// Logging macros
#define LOG_TAG "Tun2SocksBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__) // For more verbose debugging
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__) // <-- ADDED THIS LINE

// Global state for the tun2socks thread
static std::thread tun2socksThread;
static std::atomic<bool> running = false; // Use atomic for thread safety

// Global JNI variables for callbacks
static JavaVM *g_JavaVM = nullptr;
static jobject g_CallbackObject = nullptr; // Global reference to the Java Tun2SocksBridge object


// Global statistics
static std::atomic<long long> g_uploadedBytes(0);
static std::atomic<long long> g_downloadedBytes(0);
static std::atomic<long long> g_lastLatencyMs(0); // Placeholder for latency

// Global protocol variable
static std::string g_protocol;




// JNI_OnLoad is called when the native library is loaded by the Java VM.
// It's a good place to cache the JavaVM pointer.
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    LOGI("JNI_OnLoad called, JavaVM cached");

    g_JavaVM = vm;
    JNIEnv *env;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    LOGI("JNI_OnLoad successful.");
    return JNI_VERSION_1_6;
}


JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) {
        if (g_CallbackObject != nullptr) {
            env->DeleteGlobalRef(g_CallbackObject);
            g_CallbackObject = nullptr;
        }
    }
}

class ProxyClient {
public:
    virtual ~ProxyClient() = default;
    virtual bool connectAndHandshake(const std::string& targetHost, int targetPort) = 0;
    virtual ssize_t sendData(const void* data, size_t size) = 0;
    virtual ssize_t recvData(void* buffer, size_t size) = 0;
    virtual int getSocketFd() const = 0;
    virtual bool isConnected() const = 0;
    virtual void disconnect() = 0;
};

std::string base64_encode(const unsigned char *bytes_to_encode, size_t in_len);
// Function to call a method on the Java Tun2SocksBridge object - RE-ADDED THIS
void callJavaMethod(const char *methodName, const char *signature, ...) {
    if (!g_JavaVM || !g_CallbackObject) {
        // LOGE("Java VM or callback object not available for method: %s", methodName); // Avoid spamming on every packet if not running
        return;
    }

    JNIEnv *env;
    // Attach the current native thread to the Java VM to get a JNIEnv
    bool detached = false;
    // Check if current thread is already attached. If not, attach it.
    if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_JavaVM->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            LOGE("Failed to attach current thread to JVM for method: %s", methodName);
            return;
        }
        detached = true;
    }

    jclass cls = env->GetObjectClass(g_CallbackObject);
    if (!cls) {
        LOGE("Failed to get class for callback object for method: %s", methodName);
        if (detached) g_JavaVM->DetachCurrentThread();
        return;
    }

    jmethodID mid = env->GetMethodID(cls, methodName, signature);
    if (!mid) {
        LOGE("Failed to get method ID for %s%s", methodName, signature);
        env->DeleteLocalRef(cls);
        if (detached) g_JavaVM->DetachCurrentThread();
        return;
    }

    va_list args;
    va_start(args, signature);
    env->CallVoidMethodV(g_CallbackObject, mid, args);
    va_end(args);

    env->DeleteLocalRef(cls); // Always delete local references
    if (detached) g_JavaVM->DetachCurrentThread(); // Detach if we attached
}

// Add to tun2socks_bridge.h (if not already there)
class HttpProxyClient: public ProxyClient {
public:
    HttpProxyClient(const std::string &host, int port, const std::string &user = "",
                    const std::string &pass = "");
    ~HttpProxyClient();

    bool connectAndHandshake(const std::string &targetHost, int targetPort);
    ssize_t sendData(const void *data, size_t size);
    ssize_t recvData(void *buffer, size_t size);
    int getSocketFd() const;
    bool isConnected() const;
    void disconnect();

private:
    std::string _proxyHost;
    int _proxyPort;
    std::string _proxyUser;
    std::string _proxyPass;
    int _socketFd;
    bool _connected;

    bool sendAll(int sock, const void *buffer, size_t len);
    bool recvAll(int sock, void *buffer, size_t len);
    std::string buildConnectRequest(const std::string &targetHost, int targetPort);
};

HttpProxyClient::HttpProxyClient(const std::string &host, int port,
                                 const std::string &user, const std::string &pass)
        : _proxyHost(host), _proxyPort(port), _proxyUser(user), _proxyPass(pass),
          _socketFd(-1), _connected(false) {}

HttpProxyClient::~HttpProxyClient() {
    disconnect();
}

bool HttpProxyClient::sendAll(int sock, const void *buffer, size_t len) {
    const char *ptr = static_cast<const char *>(buffer);
    size_t total_sent = 0;
    while (total_sent < len) {
        ssize_t sent = send(sock, ptr + total_sent, len - total_sent, 0);
        if (sent <= 0) {
            if (sent == 0) {
                LOGW("HTTP sendAll: Peer closed connection while sending.");
            } else {
                LOGE("HTTP sendAll error: %s", strerror(errno));
            }
            return false;
        }
        total_sent += sent;
    }
    return true;
}

bool HttpProxyClient::recvAll(int sock, void *buffer, size_t len) {
    char *ptr = static_cast<char *>(buffer);
    size_t total_received = 0;
    while (total_received < len) {
        ssize_t received = recv(sock, ptr + total_received, len - total_received, 0);
        if (received <= 0) {
            if (received == 0) {
                LOGW("HTTP recvAll: Peer closed connection unexpectedly.");
            } else {
                LOGE("HTTP recvAll error: %s", strerror(errno));
            }
            return false;
        }
        total_received += received;
    }
    return true;
}

std::string HttpProxyClient::buildConnectRequest(const std::string &targetHost, int targetPort) {
    std::string request = "CONNECT " + targetHost + ":" + std::to_string(targetPort) + " HTTP/1.1\r\n";
    request += "Host: " + targetHost + ":" + std::to_string(targetPort) + "\r\n";

    if (!_proxyUser.empty() || !_proxyPass.empty()) {
        std::string auth = _proxyUser + ":" + _proxyPass;
        std::vector<uint8_t> authBytes(auth.begin(), auth.end());
        std::string encodedAuth = base64_encode(authBytes.data(), authBytes.size());
        request += "Proxy-Authorization: Basic " + encodedAuth + "\r\n";
    }

    request += "Proxy-Connection: keep-alive\r\n";
    request += "\r\n";

    return request;
}

bool HttpProxyClient::connectAndHandshake(const std::string &targetHost, int targetPort) {
    disconnect(); // Ensure previous connection is closed

    // Resolve proxy server address
    struct addrinfo hints, *res = nullptr, *p;
    memset(&hints, 0, sizeof hints);
    hints.ai_family = AF_UNSPEC;    // Allow IPv4 or IPv6
    hints.ai_socktype = SOCK_STREAM;
    hints.ai_protocol = IPPROTO_TCP;

    char portStr[16];
    snprintf(portStr, sizeof(portStr), "%d", _proxyPort);

    int status = getaddrinfo(_proxyHost.c_str(), portStr, &hints, &res);
    if (status != 0) {
        LOGE("HTTP: Failed to resolve proxy host '%s': %s",
             _proxyHost.c_str(), gai_strerror(status));
        return false;
    }

    // Try each resolved address until we successfully connect
    for (p = res; p != nullptr; p = p->ai_next) {
        _socketFd = socket(p->ai_family, p->ai_socktype, p->ai_protocol);
        if (_socketFd == -1) {
            LOGE("HTTP: Failed to create socket: %s", strerror(errno));
            continue;
        }

        // Set timeouts
        struct timeval timeout;
        timeout.tv_sec = 5;
        timeout.tv_usec = 0;
        setsockopt(_socketFd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
        setsockopt(_socketFd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));

        if (connect(_socketFd, p->ai_addr, p->ai_addrlen) == 0) {
            _connected = true;
            break;
        }

        LOGE("HTTP: Connection failed: %s", strerror(errno));
        close(_socketFd);
        _socketFd = -1;
        _connected = false;
    }

    freeaddrinfo(res);

    if (_socketFd == -1) {
        LOGE("HTTP: Failed to connect to any proxy address for %s:%d",
             _proxyHost.c_str(), _proxyPort);
        return false;
    }

    // Send HTTP CONNECT request
    std::string request = buildConnectRequest(targetHost, targetPort);
    if (!sendAll(_socketFd, request.c_str(), request.length())) {
        LOGE("HTTP: Failed to send CONNECT request");
        disconnect();
        return false;
    }

    // Read response (simplified - proper HTTP response parsing would be better)
    char response[1024];
    ssize_t bytesRead = recv(_socketFd, response, sizeof(response) - 1, 0);
    if (bytesRead <= 0) {
        LOGE("HTTP: Failed to read CONNECT response");
        disconnect();
        return false;
    }
    response[bytesRead] = '\0';

    // Check for "200 Connection established" (simplified check)
    if (strstr(response, "200") == nullptr) {
        LOGE("HTTP: CONNECT failed. Response: %s", response);
        disconnect();
        return false;
    }

    LOGI("HTTP: Connected to target %s:%d via proxy", targetHost.c_str(), targetPort);
    _connected = true;
    return true;
}

ssize_t HttpProxyClient::sendData(const void *data, size_t size) {
    if (_socketFd == -1) {
        LOGE("HTTP: Attempted to send data on closed socket");
        return -1;
    }
    ssize_t sent = send(_socketFd, data, size, 0);
    if (sent < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return 0;
        } else {
            LOGE("HTTP send error: %s", strerror(errno));
            disconnect();
            return -1;
        }
    }
    if (sent > 0) {
        g_uploadedBytes.fetch_add(sent, std::memory_order_relaxed);
    }
    return sent;
}

ssize_t HttpProxyClient::recvData(void *buffer, size_t size) {
    if (_socketFd == -1 || !_connected) {
        LOGE("HTTP: Attempted to receive data on closed or disconnected socket");
        return -1;
    }
    ssize_t received = recv(_socketFd, buffer, size, 0);
    if (received < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return 0;
        } else {
            LOGE("HTTP recv error: %s", strerror(errno));
            disconnect();
            return -1;
        }
    } else if (received == 0) {
        LOGI("HTTP recvData: Peer closed connection orderly.");
        disconnect();
        return -1;
    } else {
        g_downloadedBytes.fetch_add(received, std::memory_order_relaxed);
    }
    return received;
}

// Add this utility function somewhere in your C++ file
static const std::string base64_chars =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        "abcdefghijklmnopqrstuvwxyz"
        "0123456789+/";

std::string base64_encode(const unsigned char *bytes_to_encode, size_t in_len) {
    std::string ret;
    int i = 0;
    int j = 0;
    unsigned char char_array_3[3];
    unsigned char char_array_4[4];

    while (in_len--) {
        char_array_3[i++] = *(bytes_to_encode++);
        if (i == 3) {
            char_array_4[0] = (char_array_3[0] & 0xfc) >> 2;
            char_array_4[1] = ((char_array_3[0] & 0x03) << 4) + ((char_array_3[1] & 0xf0) >> 4);
            char_array_4[2] = ((char_array_3[1] & 0x0f) << 2) + ((char_array_3[2] & 0xc0) >> 6);
            char_array_4[3] = char_array_3[2] & 0x3f;

            for(i = 0; (i <4) ; i++)
                ret += base64_chars[char_array_4[i]];
            i = 0;
        }
    }

    if (i) {
        for(j = i; j < 3; j++)
            char_array_3[j] = '\0';

        char_array_4[0] = (char_array_3[0] & 0xfc) >> 2;
        char_array_4[1] = ((char_array_3[0] & 0x03) << 4) + ((char_array_3[1] & 0xf0) >> 4);
        char_array_4[2] = ((char_array_3[1] & 0x0f) << 2) + ((char_array_3[2] & 0xc0) >> 6);
        char_array_4[3] = char_array_3[2] & 0x3f;

        for (j = 0; (j < i + 1); j++)
            ret += base64_chars[char_array_4[j]];

        while((i++ < 3))
            ret += '=';
    }

    return ret;
}
void HttpProxyClient::disconnect() {
    if (_socketFd != -1) {
        close(_socketFd);
        _socketFd = -1;
        _connected = false;
        LOGI("HTTP: Disconnected.");
    }
}

int HttpProxyClient::getSocketFd() const {
    return _socketFd;
}

bool HttpProxyClient::isConnected() const {
    return _socketFd != -1 && _connected;
}


// --- Simplified Network Header Structures ---
#pragma pack(push, 1)

struct IPv4Header {
    uint8_t ihl_version;
    uint8_t dscp_ecn;
    uint16_t total_length;
    uint16_t identification;
    uint16_t flags_fragment_offset;
    uint8_t time_to_live;
    uint8_t protocol;
    uint16_t header_checksum;
    uint32_t src_ip;
    uint32_t dst_ip;

    uint8_t getVersion() const { return ihl_version >> 4; }

    uint8_t getIHL() const { return ihl_version & 0x0F; }
};


#pragma pack(push, 1)

struct IPv6Header {
    union {
        struct {
            uint32_t ver_tc_flow;  // Version (4 bits), Traffic Class (8 bits), Flow Label (20 bits)
        };
        uint8_t ver_tc_flow_bytes[4];
    };
    uint16_t payload_length;
    uint8_t next_header;
    uint8_t hop_limit;
    uint8_t src_addr[16];
    uint8_t dst_addr[16];

    uint8_t getVersion() const {
        return (ver_tc_flow_bytes[0] >> 4) & 0x0F;
    }
};


#pragma pack(pop)

struct TCPHeader {
    uint16_t src_port;
    uint16_t dst_port;
    uint32_t sequence_number;
    uint32_t acknowledgment_number;
    uint8_t offset_reserved_flags; // 4 bits Data Offset, 3 bits Reserved, 1 bit NS (ECN)
    uint8_t flags; // CWR, ECE, URG, ACK, PSH, RST, SYN, FIN
    uint16_t window_size;
    uint16_t checksum;
    uint16_t urgent_pointer;

    uint8_t getDataOffset() const { return (offset_reserved_flags >> 4) & 0x0F; }
    // These boolean flags should align with the 'flags' field, not offset_reserved_flags
    bool isSYN() const { return (flags & 0x02) != 0; } // SYN is bit 1
    bool isACK() const { return (flags & 0x10) != 0; } // ACK is bit 4
    bool isFIN() const { return (flags & 0x01) != 0; } // FIN is bit 0
    bool isRST() const { return (flags & 0x04) != 0; } // RST is bit 2
};

#pragma pack(pop)


// --- SOCKS5 Client (Simplified) ---
class Socks5Client : public ProxyClient{


public:
    Socks5Client(const std::string &host, int port, const std::string &user = "",
                 const std::string &pass = "") :
            _socks5Host(host), _socks5Port(port), _socks5User(user), _socks5Pass(pass),
            _socketFd(-1) , _connected(false) {}

    ~Socks5Client() {
        disconnect();
    }

    bool connectAndHandshake(const std::string &targetHost, int targetPort);

    ssize_t sendData(const void *data, size_t size);

    ssize_t recvData(void *buffer, size_t size);

    int getSocketFd() const;

    bool isConnected() const;

    void disconnect();

private:
    std::string _socks5Host;
    int _socks5Port;
    std::string _socks5User;
    std::string _socks5Pass;
    int _socketFd;
    bool _connected;

    bool sendAll(int sock, const void *buffer, size_t len);

    bool recvAll(int sock, void *buffer, size_t len);

    bool performUsernamePasswordAuth(int sock);
};


// ConnectionState struct to hold per-connection TCP state
struct ConnectionState {
    std::unique_ptr<ProxyClient> client;
//    std::unique_ptr<Socks5Client> client;
    uint32_t next_seq_from_client; // Expected next sequence number from the client
    uint32_t next_seq_from_server; // Next sequence number for packets sent to the client
    bool connected; // True if SOCKS5 connection is established
    // Add buffers for out-of-order data, retransmission queues, etc. here for a full TCP stack

    // Original client/target details for packet reconstruction
    std::string client_ip;
    int client_port;
    std::string target_ip;
    int target_port;
    bool is_ipv6; // To know if the original connection was IPv6 or IPv4

    // TCP Sequence and Acknowledgment Numbers
    uint32_t client_seq_num; // Next sequence number expected FROM client (Tun side)
    uint32_t server_seq_num; // Next sequence number to send TO client (Tun side)

    // Add other TCP state flags as needed for a robust state machine
    // bool syn_received_from_client;
    // bool syn_ack_sent_to_client;
    // bool fin_received_from_client;
    // bool fin_received_from_server;

    ConnectionState() : client(nullptr), client_port(0), target_port(0), is_ipv6(false),
                        client_seq_num(0), server_seq_num(0) {}
};

// Global map to store active connections
std::map<std::string, std::unique_ptr<ConnectionState>> activeConnections;
std::mutex g_connectionsMutex;




// Random number generator for initial sequence numbers
std::random_device rd;
std::mt19937 gen(rd());
std::uniform_int_distribution<uint32_t> distrib(0, 0xFFFFFFFF);

// Macro definitions for TCP flags for clarity
#define TCP_FIN 0x01 // No more data from sender
#define TCP_SYN 0x02 // Synchronize sequence numbers
#define TCP_RST 0x04 // Reset the connection
#define TCP_PSH 0x08 // Push function
#define TCP_ACK 0x10 // Acknowledgment field significant
#define TCP_URG 0x20 // Urgent pointer field significant




bool Socks5Client::sendAll(int sock, const void *buffer, size_t len) {
    const char *ptr = static_cast<const char *>(buffer);
    size_t total_sent = 0;
    while (total_sent < len) {
        ssize_t sent = send(sock, ptr + total_sent, len - total_sent, 0);
        if (sent <= 0) {
            // Error or peer closed connection (send will return 0 if peer closed write end)
            if (sent == 0) {
                LOGW("SOCKS5 sendAll: Peer closed connection while sending.");
            } else {
                LOGE("SOCKS5 sendAll error: %s", strerror(errno));
            }
            return false;
        }
        total_sent += sent;
    }
    return true;
}


bool Socks5Client::recvAll(int sock, void *buffer, size_t len) {
    char *ptr = static_cast<char *>(buffer);
    size_t total_received = 0;
    while (total_received < len) {
        ssize_t received = recv(sock, ptr + total_received, len - total_received, 0);
        if (received <= 0) {
            // Error or peer closed connection (recv will return 0 if peer closed)
            if (received == 0) {
                LOGW("SOCKS5 recvAll: Peer closed connection unexpectedly.");
            } else {
                LOGE("SOCKS5 recvAll error: %s", strerror(errno));
            }
            return false;
        }
        total_received += received;
    }
    return true;
}


bool Socks5Client::performUsernamePasswordAuth(int sock) {
    if (_socks5User.empty() && _socks5Pass.empty()) {
        return true;
    }

    std::vector<uint8_t> auth_request;
    auth_request.push_back(0x01); // VER: Username/Password authentication version
    auth_request.push_back(static_cast<uint8_t>(_socks5User.length()));
    for (char c: _socks5User) { auth_request.push_back(static_cast<uint8_t>(c)); }
    auth_request.push_back(static_cast<uint8_t>(_socks5Pass.length()));
    for (char c: _socks5Pass) { auth_request.push_back(static_cast<uint8_t>(c)); }

    if (!sendAll(sock, auth_request.data(), auth_request.size())) {
        LOGE("SOCKS5 Auth: Failed to send authentication request.");
        return false;
    }

    uint8_t auth_response[2];
    if (!recvAll(sock, auth_response, sizeof(auth_response))) {
        LOGE("SOCKS5 Auth: Failed to receive authentication response.");
        return false;
    }

    if (auth_response[0] != 0x01 || auth_response[1] != 0x00) {
        LOGE("SOCKS5 Auth: Authentication failed. Status: %d", (int) auth_response[1]);
        return false;
    }

    LOGI("SOCKS5 Auth: Authentication successful.");
    if (g_JavaVM && g_CallbackObject) { // Check if JNI callback is available
        JNIEnv *env_local = nullptr;
        bool attached = false;
        // Attach only if not already attached
        if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
            if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) {
                attached = true;
            } else {
                LOGE("SOCKS5 Auth: Failed to attach current thread for Java log callback.");
                return true; // Don't fail auth just because logging failed
            }
        }
        callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                       env_local->NewStringUTF("SOCKS5 Authentication successful."));
        if (attached) {
            g_JavaVM->DetachCurrentThread();
        }
    }
    return true;
}


bool Socks5Client::connectAndHandshake(const std::string &targetHost, int targetPort) {
    disconnect(); // Ensure previous connection is closed

    // Step 1: Resolve proxy server address
    struct addrinfo hints, *res = nullptr, *p;
    memset(&hints, 0, sizeof hints);
    hints.ai_family = AF_UNSPEC;    // Allow IPv4 or IPv6
    hints.ai_socktype = SOCK_STREAM;
    hints.ai_protocol = IPPROTO_TCP;

    char portStr[16];
    snprintf(portStr, sizeof(portStr), "%d", _socks5Port);

    int status = getaddrinfo(_socks5Host.c_str(), portStr, &hints, &res);
    if (status != 0) {
        LOGE("SOCKS5: Failed to resolve proxy host '%s': %s",
             _socks5Host.c_str(), gai_strerror(status));
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) {
                    attached = true;
                }
            }
            if (env_local) { // Ensure env_local is valid before calling JNI functions
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF(("Failed to resolve proxy: " +
                                                        std::string(gai_strerror(status))).c_str()));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        return false;

    }


    // Try each resolved address until we successfully connect
    for (p = res; p != nullptr; p = p->ai_next) {
        _socketFd = socket(p->ai_family, p->ai_socktype, p->ai_protocol);
        if (_socketFd == -1) {
            LOGE("SOCKS5: Failed to create socket: %s", strerror(errno));
            continue; // Try next address
        }

        char ip_str[INET6_ADDRSTRLEN];
        if (p->ai_family == AF_INET) {
            inet_ntop(AF_INET, &(((sockaddr_in*)p->ai_addr)->sin_addr), ip_str, sizeof(ip_str));
        } else if (p->ai_family == AF_INET6) {
            inet_ntop(AF_INET6, &(((sockaddr_in6*)p->ai_addr)->sin6_addr), ip_str, sizeof(ip_str));
        } else {
            strcpy(ip_str, "unknown");
        }
        LOGD("Attempting connection to proxy at %s:%d (%s)...", ip_str, _socks5Port,
             (p->ai_family == AF_INET) ? "IPv4" : "IPv6");


        if (connect(_socketFd, p->ai_addr, p->ai_addrlen) == 0) {
            LOGD("Connected to proxy server at %s:%d", ip_str, _socks5Port);
            _connected = true; // Mark as connected
            break; // Success!
        }

        LOGE("Connection failed to %s:%d: %s", ip_str, _socks5Port, strerror(errno));
        close(_socketFd); // Close the failed socket
        _socketFd = -1;
        _connected = false;
    }

    freeaddrinfo(res);

    if (_socketFd == -1) {
        LOGE("SOCKS5: Failed to connect to any proxy address for %s:%d",
             _socks5Host.c_str(), _socks5Port);
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) {
                    attached = true;
                }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF(
                                       ("Failed to connect to proxy: " + _socks5Host + ":" +
                                        std::to_string(_socks5Port)).c_str()));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        return false;
    }



    // Step 2: SOCKS5 Handshake - Propose Authentication Methods
    std::vector<uint8_t> handshake_request_methods;
    handshake_request_methods.push_back(0x05); // SOCKS5 VER
    if (!_socks5User.empty() || !_socks5Pass.empty()) {
        handshake_request_methods.push_back(0x02); // NMETHODS: 2
        handshake_request_methods.push_back(0x00); // Method 0x00: NO AUTH
        handshake_request_methods.push_back(0x02); // Method 0x02: USERNAME/PASSWORD
    } else {
        handshake_request_methods.push_back(0x01); // NMETHODS: 1
        handshake_request_methods.push_back(0x00); // Method 0x00: NO AUTH
    }

    if (!sendAll(_socketFd, handshake_request_methods.data(), handshake_request_methods.size())) {
        disconnect();
        return false;
    }

    // Server response: VER (1 byte), METHOD (1 byte)
    uint8_t handshake_response[2];
    if (!recvAll(_socketFd, handshake_response, sizeof(handshake_response))) {
        disconnect();
        return false;
    }

    if (handshake_response[0] != 0x05) {
        LOGE("SOCKS5: Proxy handshake failed or unexpected VER: %d", (int) handshake_response[0]);
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("SOCKS5: Proxy handshake failed (invalid version)"));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        disconnect();
        return false;
    }

    // Handle chosen authentication method
    if (handshake_response[1] == 0x00) { // NO AUTHENTICATION REQUIRED
        LOGI("SOCKS5: No authentication required by proxy.");
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("SOCKS5: No authentication required"));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
    } else if (handshake_response[1] == 0x02) { // USERNAME/PASSWORD
        if (!performUsernamePasswordAuth(_socketFd)) {
            LOGE("SOCKS5: Username/Password authentication failed.");
            disconnect();
            return false;
        }
    } else {
        LOGE("SOCKS5: Proxy selected unsupported authentication method: %d",
             (int) handshake_response[1]);
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("SOCKS5: Unsupported authentication method"));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        disconnect();
        return false;
    }

    // Step 3: SOCKS5 CONNECT Command
    std::vector<uint8_t> connect_request;
    connect_request.push_back(0x05); // VER: SOCKS5
    connect_request.push_back(0x01); // CMD: CONNECT
    connect_request.push_back(0x00); // RSV: Reserved

    // Determine address type for target host
    struct in_addr ipv4_addr;
    struct in6_addr ipv6_addr;

    if (inet_pton(AF_INET, targetHost.c_str(), &ipv4_addr) > 0) {
        connect_request.push_back(0x01); // ATYP: IPv4
        const uint8_t *ip_bytes = reinterpret_cast<const uint8_t *>(&ipv4_addr.s_addr);
        for (int i = 0; i < 4; ++i) {
            connect_request.push_back(ip_bytes[i]);
        }
    } else if (inet_pton(AF_INET6, targetHost.c_str(), &ipv6_addr) > 0) {
        connect_request.push_back(0x04); // ATYP: IPv6
        const uint8_t *ip_bytes = reinterpret_cast<const uint8_t *>(&ipv6_addr.s6_addr);
        for (int i = 0; i < 16; ++i) {
            connect_request.push_back(ip_bytes[i]);
        }
    } else { // Domain name (ATYP 0x03)
        if (targetHost.length() == 0 || targetHost.length() > 255) {
            LOGE("SOCKS5: Invalid domain name length (%zu).", targetHost.length());
            if (g_JavaVM && g_CallbackObject) {
                JNIEnv *env_local = nullptr;
                bool attached = false;
                if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                    if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
                }
                if (env_local) {
                    callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                                   env_local->NewStringUTF("SOCKS5: Domain name too long or empty"));
                }
                if (attached) g_JavaVM->DetachCurrentThread();
            }
            disconnect();
            return false;
        }
        connect_request.push_back(0x03); // ATYP: Domain name
        connect_request.push_back(static_cast<uint8_t>(targetHost.length()));
        for (char c: targetHost) {
            connect_request.push_back(static_cast<uint8_t>(c));
        }
    }

    // Add target port
    connect_request.push_back(static_cast<uint8_t>((targetPort >> 8) & 0xFF));
    connect_request.push_back(static_cast<uint8_t>(targetPort & 0xFF));

    if (!sendAll(_socketFd, connect_request.data(), connect_request.size())) {
        disconnect();
        return false;
    }

    // Step 4: Handle CONNECT response
    uint8_t cmd_response_header[4];
    if (!recvAll(_socketFd, cmd_response_header, sizeof(cmd_response_header))) {
        disconnect();
        return false;
    }

    if (cmd_response_header[0] != 0x05 || cmd_response_header[1] != 0x00) {
        LOGE("SOCKS5: Connect command failed. VER=%d, REP=%d",
             (int) cmd_response_header[0], (int) cmd_response_header[1]);
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF(("SOCKS5 connect failed (code " +
                                                        std::to_string(cmd_response_header[1]) +
                                                        ")").c_str()));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        disconnect();
        return false;
    }

    // Read BND.ADDR and BND.PORT based on ATYP
    uint8_t bound_addr_len = 0;
    if (cmd_response_header[3] == 0x01) { // IPv4
        bound_addr_len = 4;
    } else if (cmd_response_header[3] == 0x03) { // Domain name
        uint8_t domain_len;
        if (!recvAll(_socketFd, &domain_len, 1)) {
            disconnect();
            return false;
        }
        bound_addr_len = domain_len;
    } else if (cmd_response_header[3] == 0x04) { // IPv6
        bound_addr_len = 16;
    }

    std::vector<uint8_t> bound_addr(bound_addr_len);
    if (bound_addr_len > 0 && !recvAll(_socketFd, bound_addr.data(), bound_addr_len)) {
        disconnect();
        return false;
    }

    uint8_t bound_port_bytes[2];
    if (!recvAll(_socketFd, bound_port_bytes, 2)) {
        disconnect();
        return false;
    }
// In Socks5Client::connectAndHandshake()
// Add timeout for socket operations
    struct timeval timeout;
    timeout.tv_sec = 5;  // 5 second timeout
    timeout.tv_usec = 0;

    if (setsockopt(_socketFd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout)) < 0) {
        LOGE("Failed to set receive timeout: %s", strerror(errno));
    }

    if (setsockopt(_socketFd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout)) < 0) {
        LOGE("Failed to set send timeout: %s", strerror(errno));
    }
    LOGI("SOCKS5: Connected to target %s:%d via proxy", targetHost.c_str(), targetPort);
    if (g_JavaVM && g_CallbackObject) {
        JNIEnv *env_local = nullptr;
        bool attached = false;
        if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
            if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
        }
        if (env_local) {
            callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                           env_local->NewStringUTF(("Connected to target: " + targetHost + ":" +
                                                    std::to_string(targetPort)).c_str()));
        }
        if (attached) g_JavaVM->DetachCurrentThread();
    }
    _connected = true; // Mark as successfully connected to target via proxy
    return true;

}


ssize_t Socks5Client::sendData(const void *data, size_t size) {

    if (_socketFd == -1) {
        LOGE("SOCKS5: Attempted to send data on closed socket");
        return -1;
    }
    ssize_t sent = send(_socketFd, data, size, 0);


    if (sent < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return 0;  // No data sent yet, but not an error; retry later
        } else {
            LOGE("SOCKS5 send error: %s", strerror(errno));
            disconnect(); // Disconnect on actual error
            return -1;
        }
    }
    if (sent > 0) {
        g_uploadedBytes.fetch_add(sent, std::memory_order_relaxed);
    }
    return sent;
}


ssize_t Socks5Client::recvData(void *buffer, size_t size) {
    if (_socketFd == -1 || !_connected) { // Check both socket FD and internal connected flag
        LOGE("SOCKS5: Attempted to receive data on closed or disconnected socket.");
        return -1;
    }
    ssize_t received = recv(_socketFd, buffer, size, 0);

    if (received < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            return 0;  // No data available yet, but not an error; retry later
        } else {
            LOGE("SOCKS5 recv error: %s", strerror(errno));
            disconnect(); // Disconnect on actual error
            return -1;
        }
    } else if (received == 0) {
        // Peer performed an orderly shutdown (EOF)
        LOGI("SOCKS5 recvData: Peer closed connection orderly.");
        disconnect(); // Disconnect our side as well
        return -1; // Indicate end-of-file/connection closed by peer
    } else { // received > 0
        g_downloadedBytes.fetch_add(received, std::memory_order_relaxed);
    }
    return received;
}


void Socks5Client::disconnect() {
    if (_socketFd != -1) {
        close(_socketFd);
        _socketFd = -1; // Reset socket file descriptor
        _connected = false; // Reset connection status
        LOGI("SOCKS5: Disconnected.");

        // Call Java method for log
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("SOCKS5 connection disconnected."));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
    }
}

int Socks5Client::getSocketFd() const {
    return _socketFd;
}

bool Socks5Client::isConnected() const {
    return _socketFd != -1 && _connected;
}

/**
 * @brief Calculates the Internet checksum (one's complement sum).
 *
 * @param buffer Pointer to the data to checksum.
 * @param size Size of the data in bytes.
 * @return The calculated 16-bit checksum in network byte order.
 */
uint16_t calculateChecksum(const void *buffer, size_t size) {
    const uint16_t *buf = static_cast<const uint16_t *>(buffer);
    uint32_t sum = 0;
    size_t length = size;

    while (length > 1) {
        sum += *buf++;
        length -= 2;
    }

    if (length == 1) { // Handle odd length
        sum += *reinterpret_cast<const uint8_t *>(buf);
    }

    sum = (sum >> 16) + (sum & 0xFFFF); // Add carries
    sum += (sum >> 16);                 // Add carries again for any new carry
    return static_cast<uint16_t>(~sum); // One's complement
}









void sendTcpResponse(int tunFd, const std::string& srcIp, const std::string& dstIp,
                     int srcPort, int dstPort,
                     uint32_t sequenceNumber, uint32_t acknowledgmentNumber,
                     bool isSYN, bool isACK, bool isFIN, bool isRST, bool isPUSH, bool isURG,
                     bool isIPv6, const void* payload = nullptr, size_t payloadSize = 0) {

    // TCP Header fixed size (without options)
    const size_t tcpHeaderFixedLen = sizeof(TCPHeader);
    const size_t totalTcpLength = tcpHeaderFixedLen + payloadSize;

    std::vector<uint8_t> packetBuffer;
    size_t ipHeaderLen;

    // --- IP Header Construction ---
    if (!isIPv6) {
        // IPv4 Header
        ipHeaderLen = sizeof(IPv4Header);
        packetBuffer.resize(ipHeaderLen + totalTcpLength);
        IPv4Header *ipv4Hdr = reinterpret_cast<IPv4Header*>(packetBuffer.data());
        memset(ipv4Hdr, 0, ipHeaderLen);

        ipv4Hdr->ihl_version = (0x4 << 4) | (ipHeaderLen / 4); // Version 4, IHL (header length in 32-bit words)
        ipv4Hdr->total_length = htons(static_cast<uint16_t>(ipHeaderLen + totalTcpLength));
        ipv4Hdr->identification = htons(0x1234); // Arbitrary ID
        ipv4Hdr->flags_fragment_offset = htons(0x0000); // No fragmentation
        ipv4Hdr->time_to_live = 64; // Standard TTL
        ipv4Hdr->protocol = IPPROTO_TCP; // TCP protocol

        inet_pton(AF_INET, srcIp.c_str(), &(ipv4Hdr->src_ip));
        inet_pton(AF_INET, dstIp.c_str(), &(ipv4Hdr->dst_ip));

        // IPv4 Header Checksum Calculation
        // Set to 0 before calculation
        ipv4Hdr->header_checksum = 0;
        ipv4Hdr->header_checksum = calculateChecksum(ipv4Hdr, ipHeaderLen);

    } else {
        // IPv6 Header
        ipHeaderLen = sizeof(IPv6Header);
        packetBuffer.resize(ipHeaderLen + totalTcpLength);
        IPv6Header *ipv6Hdr = reinterpret_cast<IPv6Header*>(packetBuffer.data());
        memset(ipv6Hdr, 0, ipHeaderLen);

        ipv6Hdr->ver_tc_flow = htonl(0x60000000); // Version 6, Traffic Class 0, Flow Label 0
        ipv6Hdr->payload_length = htons(static_cast<uint16_t>(totalTcpLength));
        ipv6Hdr->next_header = IPPROTO_TCP; // TCP protocol
        ipv6Hdr->hop_limit = 64; // Standard Hop Limit

        inet_pton(AF_INET6, srcIp.c_str(), ipv6Hdr->src_addr);
        inet_pton(AF_INET6, dstIp.c_str(), ipv6Hdr->dst_addr);
    }

    // --- TCP Header Construction ---
    TCPHeader *tcpHdr = reinterpret_cast<TCPHeader*>(packetBuffer.data() + ipHeaderLen);
    memset(tcpHdr, 0, tcpHeaderFixedLen);

    tcpHdr->src_port = htons(static_cast<uint16_t>(srcPort));
    tcpHdr->dst_port = htons(static_cast<uint16_t>(dstPort));
    tcpHdr->sequence_number = htonl(sequenceNumber);
    tcpHdr->acknowledgment_number = htonl(acknowledgmentNumber);

    // Data Offset (4 bits, in 32-bit words, minimum 5 for 20 bytes)
    tcpHdr->offset_reserved_flags = (tcpHeaderFixedLen / 4) << 4;

    // TCP Flags
    if (isSYN) tcpHdr->flags |= 0x02; // SYN
    if (isACK) tcpHdr->flags |= 0x10; // ACK
    if (isFIN) tcpHdr->flags |= 0x01; // FIN
    if (isRST) tcpHdr->flags |= 0x04; // RST
    if (isPUSH) tcpHdr->flags |= 0x08; // PUSH
    if (isURG) tcpHdr->flags |= 0x20; // URG

    tcpHdr->window_size = htons(65535); // Standard max window size (or dynamically adjust)
    tcpHdr->urgent_pointer = 0;

    // Copy Payload Data
    if (payload && payloadSize > 0) {
        memcpy(packetBuffer.data() + ipHeaderLen + tcpHeaderFixedLen, payload, payloadSize);
    }

    // --- TCP Checksum Calculation (requires pseudo-header) ---
    std::vector<uint8_t> pseudoHeaderAndTcpPacket;
    if (!isIPv6) {
        // IPv4 Pseudo-header: Src IP (4), Dst IP (4), Zero (1), Protocol (1), TCP Length (2)
        pseudoHeaderAndTcpPacket.resize(12 + totalTcpLength);
        uint8_t *ph = pseudoHeaderAndTcpPacket.data();

        // Src IP
        memcpy(ph, &(reinterpret_cast<IPv4Header*>(packetBuffer.data())->src_ip), 4);
        ph += 4;
        // Dst IP
        memcpy(ph, &(reinterpret_cast<IPv4Header*>(packetBuffer.data())->dst_ip), 4);
        ph += 4;
        *ph++ = 0; // Zero byte
        *ph++ = IPPROTO_TCP; // Protocol
        *reinterpret_cast<uint16_t*>(ph) = htons(static_cast<uint16_t>(totalTcpLength)); // TCP Length
        ph += 2;

        // Copy TCP Header and Payload
        memcpy(ph, packetBuffer.data() + ipHeaderLen, totalTcpLength);

    } else {
        // IPv6 Pseudo-header: Src IP (16), Dst IP (16), Upper-Layer Packet Length (4), Zero (3), Next Header (1)
        pseudoHeaderAndTcpPacket.resize(40 + totalTcpLength);
        uint8_t *ph = pseudoHeaderAndTcpPacket.data();

        // Src IP
        memcpy(ph, reinterpret_cast<IPv6Header*>(packetBuffer.data())->src_addr, 16);
        ph += 16;
        // Dst IP
        memcpy(ph, reinterpret_cast<IPv6Header*>(packetBuffer.data())->dst_addr, 16);
        ph += 16;
        *reinterpret_cast<uint32_t*>(ph) = htonl(static_cast<uint32_t>(totalTcpLength)); // Upper-Layer Packet Length
        ph += 4;
        *ph++ = 0; // Zero
        *ph++ = 0; // Zero
        *ph++ = 0; // Zero
        *ph++ = IPPROTO_TCP; // Next Header

        // Copy TCP Header and Payload
        memcpy(ph, packetBuffer.data() + ipHeaderLen, totalTcpLength);
    }

    tcpHdr->checksum = calculateChecksum(pseudoHeaderAndTcpPacket.data(), pseudoHeaderAndTcpPacket.size());

    // --- Write to TUN interface ---
    ssize_t bytesWritten = write(tunFd, packetBuffer.data(), packetBuffer.size());
    if (bytesWritten == -1) {
        LOGE("Failed to write TCP response to TUN FD: %s", strerror(errno));
    } else if (bytesWritten != (ssize_t)packetBuffer.size()) {
        LOGW("Partial write to TUN FD for TCP response: %zd / %zu bytes", bytesWritten, packetBuffer.size());
    } else {
        LOGD("Successfully wrote %zd bytes TCP response to TUN FD.", bytesWritten);
    }
}


// Function to handle a single TCP packet (simplified)
// This is where you would build a TCP state machine for proper connection management.
// Function to handle a single TCP packet with IPv4/IPv6 support

// Function to handle a single TCP packet with IPv4/IPv6 support and improved state management
void handleTcpPacket(const std::vector<uint8_t> &packetData, int tunFd,
                     const std::string &proxyHost, int proxyPort,
                     const std::string &username, const std::string &password,
                     bool isIPv6) {
    std::string srcIpStr, dstIpStr;
    int srcPort, dstPort;
    size_t ipHeaderLen = 0;
    const TCPHeader *tcpHeader = nullptr;
    uint32_t sequenceNumber = 0;
    uint32_t ackNumber = 0;
    uint16_t windowSize = 0;
    uint8_t tcpFlags = 0;

    if (!isIPv6) {
        // IPv4 processing
        if (packetData.size() < sizeof(IPv4Header) + sizeof(TCPHeader)) {
            LOGE("IPv4 packet too small: %zu bytes.", packetData.size());
            return;
        }

        const IPv4Header *ipv4Header = reinterpret_cast<const IPv4Header *>(packetData.data());
        ipHeaderLen = ipv4Header->getIHL() * 4;

        if (ipHeaderLen < sizeof(IPv4Header)) {
            LOGE("Invalid IPv4 header length: %zu bytes.", ipHeaderLen);
            return;
        }

        if (packetData.size() < ipHeaderLen + sizeof(TCPHeader)) {
            LOGE("IPv4 packet too small for TCP header: %zu bytes.", packetData.size());
            return;
        }

        tcpHeader = reinterpret_cast<const TCPHeader *>(packetData.data() + ipHeaderLen);
        // Extract IPv4 addresses
        char srcIpBuf[INET_ADDRSTRLEN];
        char dstIpBuf[INET_ADDRSTRLEN];
        inet_ntop(AF_INET, &ipv4Header->src_ip, srcIpBuf, sizeof(srcIpBuf));
        inet_ntop(AF_INET, &ipv4Header->dst_ip, dstIpBuf, sizeof(dstIpBuf));
        srcIpStr = srcIpBuf;
        dstIpStr = dstIpBuf;
    } else {
        // IPv6 processing
        if (packetData.size() < sizeof(IPv6Header) + sizeof(TCPHeader)) {
            LOGE("IPv6 packet too small: %zu bytes.", packetData.size());
            return;
        }

        const IPv6Header *ipv6Header = reinterpret_cast<const IPv6Header *>(packetData.data());
        ipHeaderLen = sizeof(IPv6Header);  // Fixed size for IPv6 header

        // Handle extension headers
        uint8_t nextHeader = ipv6Header->next_header;
        const uint8_t *headerPtr = packetData.data() + sizeof(IPv6Header);
        size_t extensionLen = 0;

        // Process extension headers until TCP is found
        while (nextHeader != IPPROTO_TCP) {
            if (extensionLen > 256 || (ipHeaderLen + extensionLen + 2 > packetData.size())) { // Added boundary check
                LOGW("IPv6 extension headers too long or packet too small, giving up");
                return;
            }

            switch (nextHeader) {
                case IPPROTO_HOPOPTS:
                case IPPROTO_ROUTING:
                case IPPROTO_DSTOPTS:
                    // Ensure enough bytes are available for the extension header length field
                    if (packetData.size() < ipHeaderLen + extensionLen + 2) {
                        LOGE("IPv6 packet too small for extension header length field.");
                        return;
                    }
                    extensionLen += (*(headerPtr + 1) + 1) * 8;
                    nextHeader = *headerPtr;
                    headerPtr += (*(headerPtr + 1) + 1) * 8;
                    break;

                case IPPROTO_FRAGMENT:
                    // Ensure enough bytes are available for the fragment header
                    if (packetData.size() < ipHeaderLen + extensionLen + 8) {
                        LOGE("IPv6 packet too small for fragment header.");
                        return;
                    }
                    extensionLen += 8;
                    nextHeader = *headerPtr;
                    headerPtr += 8;
                    break;

                default:
                    LOGD("Unsupported IPv6 extension header or end of chain: %d", nextHeader);
                    return; // Unknown or unhandled extension header, drop packet
            }
        }

        ipHeaderLen += extensionLen;  // Total IP header size including extensions

        if (packetData.size() < ipHeaderLen + sizeof(TCPHeader)) {
            LOGE("IPv6 packet too small for TCP header: %zu < %zu",
                 packetData.size(), ipHeaderLen + sizeof(TCPHeader));
            return;
        }

        tcpHeader = reinterpret_cast<const TCPHeader *>(packetData.data() + ipHeaderLen);

        // Extract IPv6 addresses
        char srcIpBuf[INET6_ADDRSTRLEN];
        char dstIpBuf[INET6_ADDRSTRLEN];
        inet_ntop(AF_INET6, ipv6Header->src_addr, srcIpBuf, sizeof(srcIpBuf));
        inet_ntop(AF_INET6, ipv6Header->dst_addr, dstIpBuf, sizeof(dstIpBuf));
        srcIpStr = srcIpBuf;
        dstIpStr = dstIpBuf;
    }

    // Get TCP header length
    uint16_t tcpHeaderLen = tcpHeader->getDataOffset() * 4;
    if (tcpHeaderLen < sizeof(TCPHeader)) {
        LOGE("Invalid TCP header length: %d bytes.", tcpHeaderLen);
        return;
    }

    // Get ports
    srcPort = ntohs(tcpHeader->src_port);
    dstPort = ntohs(tcpHeader->dst_port);

    // Extract TCP metadata
    sequenceNumber = ntohl(tcpHeader->sequence_number);
    ackNumber = ntohl(tcpHeader->acknowledgment_number);
    windowSize = ntohs(tcpHeader->window_size);
    tcpFlags = tcpHeader->flags; // Use the flags field directly

    LOGD("TCP%s Packet: %s:%d -> %s:%d [Seq: %u, Ack: %u, Flags: %s%s%s%s%s%s]",
         isIPv6 ? "v6" : "v4",
         srcIpStr.c_str(), srcPort, dstIpStr.c_str(), dstPort,
         sequenceNumber, ackNumber,
         tcpHeader->isSYN() ? "SYN " : "",
         tcpHeader->isACK() ? "ACK " : "",
         tcpHeader->isFIN() ? "FIN " : "",
         tcpHeader->isRST() ? "RST " : "",
         (tcpFlags & 0x08) ? "PSH " : "", // PUSH flag
         (tcpFlags & 0x20) ? "URG " : ""  // URGENT flag
    );

    // Create connection key (include IP version for uniqueness)
    std::string connKey = (isIPv6 ? "6" : "4") + srcIpStr + ":" +
                          std::to_string(srcPort) + "-" +
                          dstIpStr + ":" + std::to_string(dstPort);

    std::lock_guard<std::mutex> lock(g_connectionsMutex);

    // --- Connection State Management ---
    // In handleTcpPacket(), modify the SYN handling section:
    // In handleTcpPacket, modify the SYN handling section:
    if (tcpHeader->isSYN() && !tcpHeader->isACK()) {
        std::unique_ptr<ProxyClient> client;

        if (g_protocol == "SOCKS5") {
            auto temp = std::make_unique<Socks5Client>(proxyHost, proxyPort, username, password);
            if (!temp->connectAndHandshake(dstIpStr, dstPort)) {
                LOGE("SOCKS5 connection failed during SYN handling");
                sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort,
                                distrib(gen), sequenceNumber + 1,
                                false, false, false, true, false, false, isIPv6);
                return;
            }
            client = std::move(temp);
        } else if (g_protocol == "HTTP") {
            auto temp = std::make_unique<HttpProxyClient>(proxyHost, proxyPort, username, password);
            if (!temp->connectAndHandshake(dstIpStr, dstPort)) {
                LOGE("HTTP proxy connection failed during SYN handling");
                sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort,
                                distrib(gen), sequenceNumber + 1,
                                false, false, false, true, false, false, isIPv6);
                return;
            }
            client = std::move(temp);
        }

        auto state = std::make_unique<ConnectionState>();
        state->client = std::move(client);  // This is the only assignment needed
        state->next_seq_from_client = sequenceNumber + 1;
        state->next_seq_from_server = distrib(gen);
        state->connected = true;
        state->client_ip = srcIpStr;
        state->client_port = srcPort;
        state->target_ip = dstIpStr;
        state->target_port = dstPort;
        state->is_ipv6 = isIPv6;

        int flags = fcntl(state->client->getSocketFd(), F_GETFL, 0);
        fcntl(state->client->getSocketFd(), F_SETFL, flags | O_NONBLOCK);

        {
            std::lock_guard<std::mutex> lock(g_connectionsMutex);
            activeConnections[connKey] = std::move(state);
        }

        sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort,
                        activeConnections[connKey]->next_seq_from_server,
                        activeConnections[connKey]->next_seq_from_client,
                        true, true, false, false, false, false, isIPv6);
        activeConnections[connKey]->next_seq_from_server++;
        return;
    }

    // Existing connection handling
    auto it = activeConnections.find(connKey);
    if (it == activeConnections.end()) {
        LOGD("No active connection found for %s. Dropping packet.", connKey.c_str());
        // Optionally send an RST back if a packet arrives for an unknown connection
        // sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort,
        //                 0, sequenceNumber + payloadSize + (tcpHeader->isFIN() ? 1 : 0),
        //                 false, false, false, true, false, false, isIPv6); // Example call
        return;
    }

    auto &state = it->second;

    // --- Basic Sequence Number Validation (part of a full TCP state machine) ---
    size_t payloadOffset = ipHeaderLen + tcpHeaderLen;
    size_t payloadSize = (packetData.size() > payloadOffset) ?
                         packetData.size() - payloadOffset : 0;

    // Check if it's an ACK to our SYN-ACK
    if (tcpHeader->isACK() && !tcpHeader->isSYN() && sequenceNumber == state->next_seq_from_client - 1) {
        LOGD("  Received ACK for our SYN-ACK from %s", connKey.c_str());
        // No need to update next_seq_from_client here unless it carries data
    } else if (sequenceNumber != state->next_seq_from_client) {
        // Out-of-order or duplicate packet from client
        LOGW("Sequence mismatch for %s: Expected %u, got %u (payload size: %zu, flags: %s%s%s%s)",
             connKey.c_str(), state->next_seq_from_client, sequenceNumber, payloadSize,
             tcpHeader->isSYN() ? "SYN " : "",
             tcpHeader->isACK() ? "ACK " : "",
             tcpHeader->isFIN() ? "FIN " : "",
             tcpHeader->isRST() ? "RST " : "");

        // Send ACK with expected sequence number (re-ACKing what we've received so far)
        // This is crucial for the client to resend or correct its sequence.
        sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort, // Swapped src/dst
                        state->next_seq_from_server, // Server's current SEQ (doesn't advance)
                        state->next_seq_from_client, // ACK for what we expect next from client
                        false, true, false, false, // Only ACK flag
                        false, false, // ADDED: isPUSH, isURG (false for ACK)
                        isIPv6);
        return; // Drop this out-of-order packet for now, client will retransmit
    }

    // Update sequence tracking (data and FIN consume sequence numbers)
    // Only update if the packet is in sequence
    if (payloadSize > 0 || tcpHeader->isSYN() || tcpHeader->isFIN()) {
        state->next_seq_from_client = sequenceNumber + payloadSize;
        if (tcpHeader->isSYN() || tcpHeader->isFIN()) { // Both SYN and FIN consume 1 sequence number
            state->next_seq_from_client++;
        }
    }


    // --- Connection Teardown ---
    if (tcpHeader->isFIN() || tcpHeader->isRST()) {
        LOGD("  Closing connection %s due to FIN/RST from client.", connKey.c_str());
        if (state->client && state->client->isConnected()) {
            state->client->disconnect(); // Disconnect SOCKS5 socket
        }
        activeConnections.erase(connKey);

        // If it's a FIN, send a FIN-ACK back to client
        if (tcpHeader->isFIN()) {
            sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort, // Swapped src/dst
                            state->next_seq_from_server, // Server's current SEQ
                            state->next_seq_from_client, // ACK for client's FIN
                            false, true, true, false, // FIN-ACK flags
                            false, false, // ADDED: isPUSH, isURG (false for FIN-ACK)
                            isIPv6);
            // Server's sequence number also increments by 1 for FIN
            state->next_seq_from_server++;
        }
        return;
    }

    // --- Forward data to SOCKS5 proxy ---
    if (payloadSize > 0) {
        const void *payload = packetData.data() + payloadOffset;
        if (state->client && state->client->isConnected()) {
            ssize_t sent = state->client->sendData(payload, payloadSize);

            if (sent > 0) {
                LOGD("Forwarded %zd/%zu bytes to SOCKS5 for %s", sent, payloadSize, connKey.c_str());

                // Send ACK back to client for successfully forwarded data
                sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort, // Swapped src/dst
                                state->next_seq_from_server, // Server's current SEQ (doesn't advance on sending ACK)
                                state->next_seq_from_client, // ACK for what we've just received from client
                                false, true, false, false, // ACK and PUSH flags, as data was pushed
                                false, false, // ADDED: isURG (false for data ACK)
                                isIPv6);
            } else if (sent < 0 && errno != EAGAIN && errno == EWOULDBLOCK) {
                // Non-blocking send returned EWOULDBLOCK, not an error.
                // Just log and continue, the select loop will handle re-attempting writes
                LOGD("SOCKS5 sendData returned EAGAIN/EWOULDBLOCK, will retry.");
            }
            else if (sent < 0) { // Real error sending to SOCKS5, disconnect and send RST to client
                LOGE("Failed to forward data to SOCKS5 for %s: %s. Sending RST.", connKey.c_str(), strerror(errno));
                uint32_t ackForClient = state->next_seq_from_client;
                state->client->disconnect();
                activeConnections.erase(connKey);
                sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort, // Swapped src/dst
                                distrib(gen), // New random SEQ for RST
                                ackForClient, // ACK for client's last SEQ
                                false, false, false, true, // RST flag
                                false, false, // ADDED: isPUSH, isURG (false for RST)
                                isIPv6);
            }
        } else {
            LOGW("Attempted to send data on non-connected SOCKS5 client for %s. Dropping data and sending RST.", connKey.c_str());
            // This case should ideally not happen with proper state management
            uint32_t ackForClient = state->next_seq_from_client;
            activeConnections.erase(connKey); // Remove stale entry
            sendTcpResponse(tunFd, dstIpStr, srcIpStr, dstPort, srcPort, // Swapped src/dst
                            distrib(gen), // New random SEQ for RST
                            ackForClient, // ACK for client's last SEQ
                            false, false, false, true, // RST flag
                            false, false, // ADDED: isPUSH, isURG (false for RST)
                            isIPv6);
        }
    }
}


// JNI function to get statistics (for periodic UI updates)
extern "C" [[maybe_unused]] JNIEXPORT jlongArray JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_getStats(JNIEnv *env, jobject) {
    jlongArray statsArray = env->NewLongArray(3); // [uploaded, downloaded, latency]
    if (statsArray == nullptr) {
        LOGE("Failed to create new long array for stats.");
        return nullptr;
    }

    jlong stats[3];
    stats[0] = g_uploadedBytes.load(std::memory_order_relaxed);
    stats[1] = g_downloadedBytes.load(std::memory_order_relaxed);
    stats[2] = g_lastLatencyMs.load(std::memory_order_relaxed);

    env->SetLongArrayRegion(statsArray, 0, 3, stats);
    return statsArray;
}


// The main loop for the TUN packet processor thread.
void runTun2Socks(int fd, const std::string &ip, int port, const std::string &protocol,
                  const std::string &username, const std::string &password) {

    g_protocol = protocol;

    LOGI("Starting tun2socks thread. Tun FD: %d, Proxy: %s:%d, Protocol: %s",
         fd, ip.c_str(), port, protocol.c_str());
    // Call Java method for status update
    if (g_JavaVM && g_CallbackObject) { // Ensure g_CallbackObject is valid before use
        JNIEnv *env_local = nullptr;
        bool attached = false;
        if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
            if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            else { LOGE("Failed to attach current thread for initial Java callbacks."); }
        }
        if (env_local) { // Only call if env_local is valid
            callJavaMethod("onStatusChanged", "(Ljava/lang/String;)V",
                           env_local->NewStringUTF("Running"));
            callJavaMethod("onLogReceived", "(Ljava/lang/String;)V", env_local->NewStringUTF(
                    ("Tun2Socks started with proxy: " + ip + ":" + std::to_string(port)).c_str()));
        }
        if (attached) { g_JavaVM->DetachCurrentThread(); }
    }

    // Set TUN FD to non-blocking mode
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags == -1) {
        LOGE("Failed to get TUN FD flags: %s", strerror(errno));
        close(fd);
        running = false;
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onError", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("Failed to set TUN FD flags."));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        return;
    }
    if (fcntl(fd, F_SETFL, flags | O_NONBLOCK) == -1) {
        LOGE("Failed to set TUN FD to non-blocking: %s", strerror(errno));
        close(fd);
        running = false;
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onError", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("Failed to set TUN FD non-blocking."));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        return;
    }

    // Handle protocol selection
    if (protocol != "SOCKS5" && protocol != "HTTP") {
        LOGE("Unsupported proxy protocol: %s. Only SOCKS5 and HTTP are implemented.", protocol.c_str());
        close(fd);
        running = false;
        if (g_JavaVM && g_CallbackObject) {
            JNIEnv *env_local = nullptr;
            bool attached = false;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
            }
            if (env_local) {
                callJavaMethod("onError", "(Ljava/lang/String;)V", env_local->NewStringUTF(
                        ("Unsupported proxy protocol: " + protocol).c_str()));
            }
            if (attached) g_JavaVM->DetachCurrentThread();
        }
        return;
    }


    LOGI("Entering main TUN processing loop");

    // Statistics tracking
    long long lastStatsUpdateTime = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::system_clock::now().time_since_epoch()).count();
    const long long STATS_UPDATE_INTERVAL_MS = 1000;

    // In runTun2Socks, before the while(running) loop:
    // Declare these ONCE before the loop
    std::map<int, std::string> socks_fd_to_key_map;
    std::vector<uint8_t> socks_buffer(65536);
    std::vector<uint8_t> tun_buffer(65536);

    while (running) {
        fd_set readfds;
        FD_ZERO(&readfds);
        FD_SET(fd, &readfds);
        int max_fd = fd;

        {
            std::lock_guard<std::mutex> lock(g_connectionsMutex);
            for (auto const& [key, connState] : activeConnections) {
                if (connState->client && connState->client->isConnected()) { // Only add connected sockets
                    int sock_fd = connState->client->getSocketFd();
                    if (sock_fd != -1) {
                        FD_SET(sock_fd, &readfds);
                        if (sock_fd > max_fd) {
                            max_fd = sock_fd;
                        }
                        socks_fd_to_key_map[sock_fd] = key;
                    }
                }
            }
        }

        struct timeval tv;
        tv.tv_sec = 1;
        tv.tv_usec = 0;

        int retval = select(max_fd + 1, &readfds, nullptr, nullptr, &tv);

        if (retval == -1) {
            if (errno == EINTR) continue;
            LOGE("select() failed: %s", strerror(errno));
            running = false;
            break;
        }

        if (retval == 0) { // Timeout
            long long currentTime = std::chrono::duration_cast<std::chrono::milliseconds>(
                    std::chrono::system_clock::now().time_since_epoch()).count();
            if (currentTime - lastStatsUpdateTime >= STATS_UPDATE_INTERVAL_MS) {
                if (g_JavaVM) {
                    JNIEnv *env_local = nullptr;
                    if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) == JNI_OK) {
                        callJavaMethod("onStatsUpdated", "(JJJ)V",
                                       g_uploadedBytes.load(std::memory_order_relaxed),
                                       g_downloadedBytes.load(std::memory_order_relaxed),
                                       g_lastLatencyMs.load(std::memory_order_relaxed));
                    }
                }
                lastStatsUpdateTime = currentTime;
            }
            continue;
        }

        // Handle TUN device data
        if (FD_ISSET(fd, &readfds)) {
            std::vector<uint8_t> buffer(65536);
            ssize_t bytesRead = read(fd, buffer.data(), buffer.size());

            if (bytesRead > 0) {
                // Get IP version from first 4 bits
                uint8_t ipVersion = buffer[0] >> 4;

                if (ipVersion == 4) {
                    // IPv4 processing
                    if (bytesRead < sizeof(IPv4Header)) {
                        LOGE("IPv4 packet too small: %zd bytes", bytesRead);
                        continue;
                    }

                    const IPv4Header *ipv4Header = reinterpret_cast<const IPv4Header *>(buffer.data());
                    uint8_t protocolType = ipv4Header->protocol;

                    // Handle protocol types
                    if (protocolType == IPPROTO_TCP) {  // TCP
                        handleTcpPacket(
                                std::vector<uint8_t>(buffer.begin(), buffer.begin() + bytesRead),
                                fd, ip, port, username, password, false);
                    }
                    else {
                        LOGD("Unhandled IPv4 protocol: %d", protocolType);
                    }
                } else if (ipVersion == 6) {
                    // IPv6 processing
                    if (bytesRead < sizeof(IPv6Header)) {
                        LOGE("IPv6 packet too small: %zd bytes", bytesRead);
                        continue;
                    }

                    const IPv6Header *ipv6Header = reinterpret_cast<const IPv6Header *>(buffer.data());
                    if (ipv6Header->getVersion() != 6) {
                        LOGE("Invalid IPv6 version: %d", ipv6Header->getVersion());
                        continue;
                    }
                    uint8_t protocolType = ipv6Header->next_header;

                    // Handle protocol types
                    if (protocolType == IPPROTO_TCP) {  // TCP
                        handleTcpPacket(
                                std::vector<uint8_t>(buffer.begin(), buffer.begin() + bytesRead),
                                fd, ip, port, username, password, true);
                    }else {
                        LOGD("Unhandled IPv6 protocol: %d", protocolType);
                    }
                }
            } else if (bytesRead < 0 && errno != EAGAIN && errno != EWOULDBLOCK) {
                LOGE("Error reading from TUN: %s", strerror(errno));
                break;
            }
        }

        // --- Handle data from SOCKS proxies (Data from SOCKS proxy to VPN client/TUN) ---
        // This loop iterates through SOCKS connections that have data ready to be read.
        // It's crucial to correctly encapsulate this data into TCP/IP packets before writing to TUN.
        for (auto const& [sock_fd, connKey] : socks_fd_to_key_map) {
            if (FD_ISSET(sock_fd, &readfds)) {
                std::unique_ptr<ConnectionState> connState_ptr;
                {
                    // Acquire mutex to safely access and move the connection state from the map.
                    std::lock_guard<std::mutex> lock(g_connectionsMutex);
                    auto it = activeConnections.find(connKey);
                    if (it == activeConnections.end()) {
                        LOGW("SOCKS FD %d ready but connection %s no longer in map. Skipping.", sock_fd, connKey.c_str());
                        continue;
                    }
                    // Move ownership of the ConnectionState to a unique_ptr for processing outside the lock.
                    connState_ptr = std::move(it->second);
                    activeConnections.erase(it); // Remove from map temporarily
                } // Mutex is released here

                if (!connState_ptr || !connState_ptr->client || !connState_ptr->client->isConnected()) {
                    LOGW("SOCKS FD %d ready but client not connected or state invalid. Skipping.", sock_fd);
                    continue;
                }

                // Receive data from the SOCKS proxy.
                ssize_t bytes_received = connState_ptr->client->recvData(socks_buffer.data(), socks_buffer.size());

                if (bytes_received > 0) {
                    LOGD("Received %zd bytes from SOCKS FD for %s", bytes_received, connKey.c_str());

                    // Create a payload vector from the received bytes.
                    std::vector<uint8_t> payload(socks_buffer.begin(), socks_buffer.begin() + bytes_received);

                    // Send the data to the TUN interface, encapsulated in a proper TCP/IP packet.
                    // This is where the application data from SOCKS is put into a network packet.
                    sendTcpResponse(fd,
                                    connState_ptr->target_ip,    // srcIp (server)
                                    connState_ptr->client_ip,     // dstIp (client)
                                    connState_ptr->target_port,   // srcPort
                                    connState_ptr->client_port,   // dstPort
                                    connState_ptr->next_seq_from_server,  // seq num
                                    connState_ptr->next_seq_from_client,  // ack num
                                    false,   // SYN
                                    true,    // ACK
                                    false,   // FIN
                                    false,   // RST
                                    true,    // PUSH
                                    false,   // URG
                                    connState_ptr->is_ipv6,
                                    socks_buffer.data(),
                                    bytes_received);

                    // Update the server's sequence number (our sent data).
                    connState_ptr->next_seq_from_server += bytes_received;

                    // Re-add the ConnectionState back to the map after processing, as it's still active.
                    std::lock_guard<std::mutex> lock(g_connectionsMutex);
                    activeConnections[connKey] = std::move(connState_ptr);

                } else if (bytes_received == 0) {
                    // SOCKS proxy closed its side of the connection (EOF).
                    LOGI("SOCKS FD EOF for %s, closing connection.", connKey.c_str());
                    connState_ptr->client->disconnect();

                    // Send a FIN-ACK to the VPN client to gracefully close the connection.
                    sendTcpResponse(fd,
                                    connState_ptr->target_ip,
                                    connState_ptr->client_ip,
                                    connState_ptr->target_port,
                                    connState_ptr->client_port,
                                    connState_ptr->next_seq_from_server,
                                    connState_ptr->next_seq_from_client,
                                    false,  // SYN
                                    true,   // ACK
                                    true,   // FIN
                                    false,  // RST
                                    false,  // PUSH
                                    false,  // URG
                                    connState_ptr->is_ipv6,
                                    nullptr,
                                    0);
                    connState_ptr->next_seq_from_server++;
                    // Connection is now considered closed, so it's not re-added to activeConnections.
                }  else { // bytes_received < 0, indicating an error or no data (EAGAIN/EWOULDBLOCK)
                    if (errno != EAGAIN && errno != EWOULDBLOCK) {
                        // A real error occurred on the SOCKS socket.
                        LOGE("Error reading from SOCKS FD for %s: %s", connKey.c_str(), strerror(errno));
                        connState_ptr->client->disconnect();

                        // Send an RST-ACK (reset) packet to the VPN client for an abrupt termination.
                        // This is the corrected function call.
                        sendTcpResponse(fd,
                                        connState_ptr->target_ip,    // srcIp (server)
                                        connState_ptr->client_ip,     // dstIp (client)
                                        connState_ptr->target_port,   // srcPort
                                        connState_ptr->client_port,   // dstPort
                                        connState_ptr->next_seq_from_server,  // seq num for the RST
                                        connState_ptr->next_seq_from_client,  // ack num
                                        false,   // SYN
                                        true,    // ACK (RST packets should also have ACK set)
                                        false,   // FIN
                                        true,    // RST
                                        false,   // PSH
                                        false,   // URG
                                        connState_ptr->is_ipv6,
                                        nullptr, // No payload for RST packet
                                        0);      // Payload length is 0

                        // Connection is terminated, so it's not re-added to activeConnections.

                    } else { // EAGAIN or EWOULDBLOCK means no data available yet, not an error.
                        // Re-add the ConnectionState to the map as it's still active.
                        std::lock_guard<std::mutex> lock(g_connectionsMutex);
                        activeConnections[connKey] = std::move(connState_ptr);
                    }
                }
            }
        }

        // Update stats and send to Java every second
        long long currentTime = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::system_clock::now().time_since_epoch()).count();
        if (currentTime - lastStatsUpdateTime >= STATS_UPDATE_INTERVAL_MS) {
            if (g_JavaVM && g_CallbackObject) { // Ensure JNI callback is available
                JNIEnv *env_local = nullptr;
                bool attached = false;
                if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
                    if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
                }
                if (env_local) {
                    callJavaMethod("onStatsUpdated", "(JJJ)V",
                                   g_uploadedBytes.load(std::memory_order_relaxed),
                                   g_downloadedBytes.load(std::memory_order_relaxed),
                                   g_lastLatencyMs.load(std::memory_order_relaxed));
                }
                if (attached) g_JavaVM->DetachCurrentThread();
            }
            lastStatsUpdateTime = currentTime;
        }

    }

    // Cleanup before exiting thread
    // Clear active connections and ensure all SOCKS5 sockets are closed
    std::lock_guard<std::mutex> cleanup_lock(g_connectionsMutex); // Lock for cleanup
    for (auto& pair : activeConnections) {
        if (pair.second && pair.second->client) {
            pair.second->client->disconnect(); // Ensure all SOCKS5 clients are disconnected
        }
    }
    activeConnections.clear(); // Clear the map

    close(fd); // Close the TUN FD
    LOGI("Tun2Socks thread exited");

    // Final Java status update
    if (g_JavaVM && g_CallbackObject) {
        JNIEnv *env_local = nullptr;
        bool attached = false;
        if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) != JNI_OK) {
            if (g_JavaVM->AttachCurrentThread(&env_local, nullptr) == JNI_OK) { attached = true; }
        }
        if (env_local) {
            callJavaMethod("onStatusChanged", "(Ljava/lang/String;)V",
                           env_local->NewStringUTF("Stopped"));
            callJavaMethod("onLogReceived", "(Ljava/lang/String;)V",
                           env_local->NewStringUTF("Tun2Socks thread exited"));
        }
        if (attached) g_JavaVM->DetachCurrentThread();
    }
}


// JNI function to start the tun2socks service
extern "C" [[maybe_unused]] JNIEXPORT void JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_startTun2Socks(JNIEnv *env,
                                                                         jobject thiz,
                                                                         jint tunFd,
                                                                         jstring jIp,
                                                                         jint jPort,
                                                                         jstring jProtocol,
                                                                         jstring jUsername,
                                                                         jstring jPassword) {
    // Store a global reference to the Java object for callbacks

    if (g_CallbackObject) {
        env->DeleteGlobalRef(g_CallbackObject);
    }
    g_CallbackObject = env->NewGlobalRef(thiz); // RE-ADDED THIS
    if (!g_CallbackObject) {
        LOGE("Failed to create global reference for Java callback object.");
        // We cannot call Java methods if this fails, so log and return
        return;
    }

    // Duplicate the file descriptor to ensure the native thread owns it
    // and it's not closed prematurely by Java garbage collection.
    int fd = dup(tunFd);
    if (fd == -1) {
        LOGE("Failed to duplicate TUN FD: %s", strerror(errno));
        // Call Java method for error - RE-ADDED CONTEXT FOR JNIENV
        if (g_JavaVM) {
            JNIEnv *env_local = nullptr;
            if (g_JavaVM->GetEnv(reinterpret_cast<void **>(&env_local), JNI_VERSION_1_6) ==
                JNI_OK) {
                callJavaMethod("onError", "(Ljava/lang/String;)V",
                               env_local->NewStringUTF("Failed to duplicate TUN FD."));
            }
        }
        env->DeleteGlobalRef(g_CallbackObject); // Clean up global ref on error
        g_CallbackObject = nullptr;
        return;
    }

    // Convert Java strings to C++ strings
    const char *ipStr = env->GetStringUTFChars(jIp, nullptr);
    const char *protoStr = env->GetStringUTFChars(jProtocol, nullptr);
    const char *userStr = jUsername ? env->GetStringUTFChars(jUsername, nullptr) : "";
    const char *passStr = jPassword ? env->GetStringUTFChars(jPassword, nullptr) : "";

    std::string ip(ipStr);
    std::string protocol(protoStr);
    std::string username(userStr);
    std::string password(passStr);

    // Release native string resources
    env->ReleaseStringUTFChars(jIp, ipStr);
    env->ReleaseStringUTFChars(jProtocol, protoStr);
    if (jUsername) env->ReleaseStringUTFChars(jUsername, userStr);
    if (jPassword) env->ReleaseStringUTFChars(jPassword, passStr);

    // If a thread is already running, stop it and wait for it to finish
    if (tun2socksThread.joinable()) {
        LOGI("Stopping existing tun2socks thread.");
        running = false; // Signal thread to stop
        tun2socksThread.join(); // Wait for thread to terminate
    }
    LOGI("startTun2Socks called with fd: %d, host: %s, port: %d", fd, ip.c_str(), jPort);

    // Reset statistics for a new connection - RE-ADDED THESE
    g_uploadedBytes.store(0, std::memory_order_relaxed);
    g_downloadedBytes.store(0, std::memory_order_relaxed);
    g_lastLatencyMs.store(0, std::memory_order_relaxed);

    running = true; // Set flag to true before starting new thread
    tun2socksThread = std::thread(runTun2Socks, fd, ip, jPort, protocol, username, password);
    LOGI("New tun2socks thread launched.");
}



// JNI function to stop the tun2socks service
extern "C" [[maybe_unused]] JNIEXPORT void JNICALL
Java_com_example_maxx_Repository_Services_Tun2SocksBridge_stopTun2Socks(JNIEnv *env, jobject) {
    LOGI("Stopping tun2socks service...");
    running = false; // Signal the thread to stop
    if (tun2socksThread.joinable()) {
        tun2socksThread.join(); // Wait for the thread to finish execution
        LOGI("Tun2socks thread successfully joined and terminated.");
    } else {
        LOGI("Tun2socks thread was not running or not joinable.");
    }
    // Release the global reference when the service stops - RE-ADDED THIS
    if (g_CallbackObject) {
        env->DeleteGlobalRef(g_CallbackObject);
        g_CallbackObject = nullptr;
    }
}
