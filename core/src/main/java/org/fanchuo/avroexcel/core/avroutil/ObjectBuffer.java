package org.fanchuo.avroexcel.core.avroutil;

import java.io.IOException;

public class ObjectBuffer<T> {
  private final int capacity;
  private final Object[] buffer;
  private final Object lock = new Object();
  private int top = 0, bottom = 0;
  private boolean closed = false;
  private Throwable crash = null;

  public ObjectBuffer(int capacity) {
    if (capacity <= 0) throw new IllegalArgumentException("capacity should be > 0");
    this.capacity = capacity + 1;
    this.buffer = new Object[this.capacity];
  }

  public void shutdown() {
    synchronized (lock) {
      this.closed = true;
      this.lock.notifyAll();
    }
  }

  public void crash(Throwable t) {
    synchronized (this.lock) {
      this.crash = t;
      shutdown();
    }
  }

  public void put(T item) throws InterruptedException, IOException {
    if (item == null) throw new IllegalArgumentException("Cannot push null value");
    synchronized (this.lock) {
      int nextTop;
      while (true) {
        if (this.closed) throw new IOException("ObjectBuffer closed");
        nextTop = (this.top + 1) % this.capacity;
        if (nextTop == bottom) this.lock.wait();
        else break;
      }
      this.buffer[this.top] = item;
      this.top = nextTop;
      this.lock.notifyAll();
    }
  }

  public T take() throws InterruptedException, BufferProducerException {
    synchronized (this.lock) {
      while (true) {
        if (top == bottom) {
          if (this.closed) {
            if (this.crash != null) throw new BufferProducerException(this.crash);
            return null;
          }
          this.lock.wait();
        } else break;
      }
      @SuppressWarnings("unchecked")
      T toReturn = (T) this.buffer[this.bottom];
      this.buffer[this.bottom] = null;
      this.bottom = (this.bottom + 1) % this.capacity;
      this.lock.notifyAll();
      return toReturn;
    }
  }
}
