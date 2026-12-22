package sun.nio.ch;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.spi.AbstractSelector;
import java.nio.channels.spi.SelectorProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tests only (round 65). Makes a computer's Java (17 or newer) wait on sockets the way Android does, so a test can see what only a phone
 * or a tablet would: Android's Selector is the old poll(2) one (libcore, sun.nio.ch.AbstractPollSelectorImpl; Android 10 and 16 alike), and
 * a key with interestOps(0) stays in the list given to the kernel, which always reports a dead socket. The Java of today takes such a key
 * out. Everything else is Java's own code: this only decides which sockets are asked about.
 *
 * Compiled into the java.base module and switched on with a property (tools/lib-androidpoll.sh):
 *   --patch-module java.base=DIR -Djava.nio.channels.spi.SelectorProvider=sun.nio.ch.AndroidPollProvider
 */
public final class AndroidPollProvider extends SelectorProviderImpl {
    @Override
    public AbstractSelector openSelector() throws IOException {
        return new AndroidPollSelector(this);
    }

    private static final class AndroidPollSelector extends SelectorImpl {
        private static final int POLLFD = 8; // struct pollfd: int fd, short events, short revents
        private static final Method POLL;

        static {
            try {
                POLL = PollSelectorImpl.class.getDeclaredMethod("poll", long.class, int.class, int.class);
                POLL.setAccessible(true);
            } catch (NoSuchMethodException e) {
                throw new ExceptionInInitializerError(e);
            }
        }

        private final List<SelectionKeyImpl> registered = new ArrayList<>();
        private final Object interruptLock = new Object();
        private boolean interruptTriggered;
        private int fd0;
        private int fd1;
        private AllocatedNativeObject arr = new AllocatedNativeObject(64 * POLLFD, false);
        private int room = 64;

        AndroidPollSelector(SelectorProvider p) throws IOException {
            super(p);
            long pipe = IOUtil.makePipe(false);
            fd0 = (int) (pipe >>> 32);
            fd1 = (int) pipe;
        }

        private void put(int i, int fd, int events) {
            arr.putInt(i * POLLFD, fd);
            arr.putShort(i * POLLFD + 4, (short) events);
            arr.putShort(i * POLLFD + 6, (short) 0);
        }

        @Override
        protected int doSelect(Consumer<SelectionKey> action, long timeout) throws IOException {
            processDeregisterQueue();
            List<SelectionKeyImpl> asked = new ArrayList<>(registered);
            int n = asked.size() + 1;
            if (n > room) {
                arr.free();
                room = n * 2;
                arr = new AllocatedNativeObject(room * POLLFD, false);
            }
            put(0, fd0, Net.POLLIN);
            for (int i = 1; i < n; i++) {
                SelectionKeyImpl k = asked.get(i - 1);
                put(i, k.getFDVal(), k.isValid() ? k.translateInterestOps() : 0); // (0 stays in the list: that is the point)
            }
            boolean blocking = timeout != 0;
            begin(blocking);
            try {
                int to = (int) Math.min(timeout, Integer.MAX_VALUE);
                long until = System.nanoTime() + timeout * 1_000_000L;
                while ((int) POLL.invoke(null, arr.address(), n, to) == IOStatus.INTERRUPTED) {
                    if (timeout > 0) {
                        to = (int) Math.max(0, (until - System.nanoTime()) / 1_000_000L);
                    }
                }
            } catch (IllegalAccessException | InvocationTargetException e) {
                throw new IOException(e);
            } finally {
                end(blocking);
            }
            processDeregisterQueue();
            int updated = 0;
            for (int i = 1; i < n; i++) {
                int r = arr.getShort(i * POLLFD + 6);
                SelectionKeyImpl k = asked.get(i - 1);
                if (r != 0 && k.isValid()) {
                    updated += processReadyEvents(r, k, action);
                }
            }
            if (arr.getShort(6) != 0) {
                synchronized (interruptLock) {
                    IOUtil.drain(fd0);
                    interruptTriggered = false;
                }
            }
            return updated;
        }

        @Override
        protected void implClose() throws IOException {
            synchronized (interruptLock) {
                interruptTriggered = true;
            }
            arr.free();
            FileDispatcherImpl.closeIntFD(fd0);
            FileDispatcherImpl.closeIntFD(fd1);
        }

        @Override
        protected void implRegister(SelectionKeyImpl k) {
            registered.add(k);
        }

        @Override
        protected void implDereg(SelectionKeyImpl k) {
            registered.remove(k);
        }

        @Override
        public void setEventOps(SelectionKeyImpl k) {
            // read afresh at every select
        }

        @Override
        public Selector wakeup() {
            synchronized (interruptLock) {
                if (!interruptTriggered) {
                    try {
                        IOUtil.write1(fd1, (byte) 0);
                    } catch (IOException e) {
                        throw new InternalError(e);
                    }
                    interruptTriggered = true;
                }
            }
            return this;
        }
    }
}
