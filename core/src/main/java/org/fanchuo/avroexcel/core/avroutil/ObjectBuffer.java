package org.fanchuo.avroexcel.core.avroutil;

import java.io.IOException;

public class ObjectBuffer<T> {
  private final int capacity;
  private final Object[] buffer;
  private final Object lock = new Object();
  private int top = 0, bottom = 0;
  private boolean closed = false;

  public ObjectBuffer(int capacity) {
    this.capacity = capacity + 1;
    this.buffer = new Object[this.capacity];
  }

  public void shutdown() {
    synchronized (lock) {
      this.closed = true;
      this.lock.notifyAll();
    }
  }

  public void put(T item) throws InterruptedException, IOException {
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
      this.lock.notify();
    }
  }

  public T take() throws InterruptedException {
    synchronized (this.lock) {
      while (true) {
        if (top == bottom) {
          if (this.closed) return null;
          this.lock.wait();
        } else break;
      }
      @SuppressWarnings("unchecked")
      T toReturn = (T) this.buffer[this.bottom];
      this.bottom = (this.bottom + 1) % this.capacity;
      this.lock.notify();
      return toReturn;
    }
  }
}
