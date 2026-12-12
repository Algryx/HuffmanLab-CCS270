package ccs270.huffman;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.NoSuchElementException;
import java.util.Objects;

final class PriorityQueues {
    private PriorityQueues() {
    }

    interface MinQueue<T> {
        void add(T value);

        /** Removes the smallest value, or throws NoSuchElementException if empty. */
        T removeMin();

        int size();
    }

    /** The capacity reserves storage for the heap. The comparator defines priority. */
    static <T> MinQueue<T> create(HuffmanCodec.Backend backend, Comparator<T> comparator, int capacity) {
        Objects.requireNonNull(comparator);
        if (capacity < 0) {
            throw new IllegalArgumentException("Queue capacity cannot be negative");
        }
        return switch (backend) {
            case HEAP -> new BinaryMinHeap<>(comparator, capacity);
            case SORTED_LIST -> new SortedLinkedList<>(comparator);
        };
    }

    private static final class BinaryMinHeap<T> implements MinQueue<T> {
        private final Comparator<T> comparator;
        private final ArrayList<T> values;

        private BinaryMinHeap(Comparator<T> comparator, int capacity) {
            this.comparator = comparator;
            values = new ArrayList<>(capacity);
        }

        @Override
        public void add(T value) {
            Objects.requireNonNull(value);
            int index = values.size();
            values.add(value);

            // Move larger parents down until the new value fits.
            while (index > 0) {
                int parentIndex = (index - 1) / 2;
                T parent = values.get(parentIndex);
                if (comparator.compare(parent, value) <= 0) {
                    break;
                }
                values.set(index, parent);
                index = parentIndex;
            }
            values.set(index, value);
        }

        @Override
        public T removeMin() {
            if (values.isEmpty()) {
                throw new NoSuchElementException("Priority queue is empty");
            }

            T minimum = values.get(0);
            T last = values.remove(values.size() - 1);
            if (!values.isEmpty()) {
                siftDown(last);
            }
            return minimum;
        }

        private void siftDown(T value) {
            int index = 0;
            int size = values.size();
            // A heap index below size / 2 has at least a left child.
            while (index < size / 2) {
                int childIndex = 2 * index + 1;
                int rightIndex = childIndex + 1;
                if (rightIndex < size && comparator.compare(values.get(rightIndex), values.get(childIndex)) < 0) {
                    childIndex = rightIndex;
                }
                T child = values.get(childIndex);
                if (comparator.compare(value, child) <= 0) {
                    break;
                }
                values.set(index, child);
                index = childIndex;
            }
            values.set(index, value);
        }

        @Override
        public int size() {
            return values.size();
        }
    }

    private static final class SortedLinkedList<T> implements MinQueue<T> {
        private final Comparator<T> comparator;
        private Entry<T> head;
        private int size;

        private SortedLinkedList(Comparator<T> comparator) {
            this.comparator = comparator;
        }

        @Override
        public void add(T value) {
            Objects.requireNonNull(value);
            if (head == null || comparator.compare(value, head.value) < 0) {
                head = new Entry<>(value, head);
            } else {
                Entry<T> previous = head;
                while (previous.next != null && comparator.compare(previous.next.value, value) <= 0) {
                    previous = previous.next;
                }
                previous.next = new Entry<>(value, previous.next);
            }
            size++;
        }

        @Override
        public T removeMin() {
            if (head == null) {
                throw new NoSuchElementException("Priority queue is empty");
            }
            T minimum = head.value;
            head = head.next;
            size--;
            return minimum;
        }

        @Override
        public int size() {
            return size;
        }

        private static final class Entry<T> {
            private final T value;
            private Entry<T> next;

            private Entry(T value, Entry<T> next) {
                this.value = value;
                this.next = next;
            }
        }
    }
}
