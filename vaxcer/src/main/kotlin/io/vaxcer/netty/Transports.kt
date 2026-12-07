package io.vaxcer.netty

import io.netty.channel.IoHandlerFactory
import io.netty.channel.ServerChannel
import io.netty.channel.nio.NioIoHandler
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.vaxcer.web.server.Transport
import org.slf4j.LoggerFactory

/** 고른 전송 방식. native 클래스는 해당 방식을 고른 경우에만 로드된다. */
internal class SelectedTransport(
    val transport: Transport,
    val ioHandlerFactory: () -> IoHandlerFactory,
    val serverChannel: Class<out ServerChannel>,
)

internal object Transports {
    private val log = LoggerFactory.getLogger(Transports::class.java)

    private val inNativeImage: Boolean get() = System.getProperty("org.graalvm.nativeimage.imagecode") != null

    fun select(requested: Transport): SelectedTransport = when (requested) {
        Transport.NIO -> nio()
        // 네이티브 이미지에서는 native 라이브러리를 실행할 때마다 임시 파일로 꺼내야 해서 시작이 수백 ms 느려진다.
        // auto 는 NIO 를 쓰고, epoll/kqueue 는 명시했을 때만 쓴다.
        Transport.AUTO -> if (inNativeImage) nio() else (probe(Transport.EPOLL) ?: probe(Transport.KQUEUE))?.let { load(it) } ?: nio()
        else -> {
            val reason = unavailableReason(requested)
            if (reason != null) {
                throw IllegalStateException(
                    "vaxcer.server.transport=${requested.name.lowercase()} 을 쓸 수 없습니다: $reason. ${hint(requested)}",
                )
            }
            load(requested)
        }
    }

    private fun nio() = SelectedTransport(Transport.NIO, { NioIoHandler.newFactory() }, NioServerSocketChannel::class.java)

    /** 쓸 수 있으면 [transport], 아니면 null. */
    private fun probe(transport: Transport): Transport? {
        val reason = unavailableReason(transport) ?: return transport
        log.debug("{} transport 를 쓰지 않습니다: {}", transport, reason)
        return null
    }

    private fun unavailableReason(transport: Transport): String? {
        val (marker, check) = when (transport) {
            Transport.EPOLL -> "io.netty.channel.epoll.Epoll" to { Native.epoll() }
            Transport.KQUEUE -> "io.netty.channel.kqueue.KQueue" to { Native.kqueue() }
            Transport.IO_URING -> "io.netty.channel.uring.IoUring" to { Native.ioUring() }
            Transport.NIO, Transport.AUTO -> return null
        }
        if (!isPresent(marker)) return "Netty native 클래스가 클래스패스에 없습니다"
        return try {
            check()
        } catch (e: LinkageError) {
            "native 라이브러리를 로드할 수 없습니다 (${e.message})"
        }
    }

    private fun load(transport: Transport): SelectedTransport = when (transport) {
        Transport.EPOLL -> Native.epollTransport()
        Transport.KQUEUE -> Native.kqueueTransport()
        Transport.IO_URING -> Native.ioUringTransport()
        Transport.NIO, Transport.AUTO -> nio()
    }

    private fun hint(transport: Transport): String = when (transport) {
        Transport.EPOLL -> "Linux 에서 io.netty:netty-transport-native-epoll:<버전>:linux-x86_64 (또는 linux-aarch_64) 를 추가하세요"
        Transport.KQUEUE -> "macOS 에서 io.netty:netty-transport-native-kqueue:<버전>:osx-aarch_64 (또는 osx-x86_64) 를 추가하세요"
        Transport.IO_URING -> "Linux 5.x 이상에서 io.netty:netty-transport-native-io_uring:<버전>:linux-x86_64 를 추가하세요"
        else -> ""
    }

    private fun isPresent(name: String): Boolean = try {
        Class.forName(name, false, Transports::class.java.classLoader)
        true
    } catch (_: ClassNotFoundException) {
        false
    } catch (_: LinkageError) {
        false
    }

    /** native 클래스를 직접 참조하는 코드. 클래스가 있는지 확인한 뒤에만 호출한다. */
    private object Native {
        fun epoll(): String? = if (io.netty.channel.epoll.Epoll.isAvailable()) null else causeOf(io.netty.channel.epoll.Epoll.unavailabilityCause())
        fun kqueue(): String? = if (io.netty.channel.kqueue.KQueue.isAvailable()) null else causeOf(io.netty.channel.kqueue.KQueue.unavailabilityCause())
        fun ioUring(): String? = if (io.netty.channel.uring.IoUring.isAvailable()) null else causeOf(io.netty.channel.uring.IoUring.unavailabilityCause())

        fun epollTransport() = SelectedTransport(
            Transport.EPOLL, { io.netty.channel.epoll.EpollIoHandler.newFactory() }, io.netty.channel.epoll.EpollServerSocketChannel::class.java,
        )

        fun kqueueTransport() = SelectedTransport(
            Transport.KQUEUE, { io.netty.channel.kqueue.KQueueIoHandler.newFactory() }, io.netty.channel.kqueue.KQueueServerSocketChannel::class.java,
        )

        fun ioUringTransport() = SelectedTransport(
            Transport.IO_URING, { io.netty.channel.uring.IoUringIoHandler.newFactory() }, io.netty.channel.uring.IoUringServerSocketChannel::class.java,
        )

        private fun causeOf(e: Throwable?): String = e?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "알 수 없는 이유"
    }
}
