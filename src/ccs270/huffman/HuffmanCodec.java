package ccs270.huffman;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.zip.CRC32;

/** Huffman coding of arbitrary bytes, including UTF-8 text. */
public final class HuffmanCodec {
    public enum Backend { HEAP, SORTED_LIST }

    private static final int ALPHABET_SIZE = 256;
    private static final int MAGIC = 0x48554646; // ASCII HUFF
    private static final int VERSION = 1;
    private static final int FIXED_HEADER_BYTES = 15;
    private static final int FREQUENCY_ENTRY_BYTES = 5;
    private static final Comparator<Node> NODE_ORDER = Comparator
            .comparingLong(Node::weight)
            .thenComparingInt(Node::minimumSymbol);

    private record Node(long weight, int minimumSymbol, Node left, Node right) {
        boolean isLeaf() {
            return left == null;
        }
    }

    private HuffmanCodec() {
    }

    public static byte[] compress(byte[] input, Backend backend) {
        long[] frequencies = countFrequencies(input);
        Node root = buildTree(frequencies, backend);
        byte[][] codes = buildCodes(root);
        int symbols = 0;
        for (long frequency : frequencies) {
            if (frequency > 0) {
                symbols++;
            }
        }

        long bitCount = encodedBitCount(frequencies, codes);
        long archiveSize = FIXED_HEADER_BYTES + FREQUENCY_ENTRY_BYTES * symbols + bytesForBits(bitCount);
        if (archiveSize > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("Compressed archive is too large for an in-memory byte array.");
        }

        ByteBuffer header = ByteBuffer.allocate((int) archiveSize);
        header.putInt(MAGIC);
        header.put((byte) VERSION);
        header.putInt(input.length);
        header.putShort((short) symbols);
        for (int symbol = 0; symbol < frequencies.length; symbol++) {
            if (frequencies[symbol] > 0) {
                header.put((byte) symbol);
                header.putInt((int) frequencies[symbol]);
            }
        }
        header.putInt(crc32(input));

        byte[] archive = header.array();
        int payloadOffset = header.position();
        long bitIndex = 0;
        for (byte value : input) {
            for (byte bit : codes[Byte.toUnsignedInt(value)]) {
                if (bit == 1) {
                    int byteIndex = payloadOffset + (int) (bitIndex / 8);
                    archive[byteIndex] |= (byte) (0x80 >>> (bitIndex % 8));
                }
                bitIndex++;
            }
        }
        return archive;
    }

    public static byte[] decompress(byte[] archive, Backend backend) throws IOException {
        return decompress(archive, backend, Integer.MAX_VALUE);
    }

    static byte[] decompress(byte[] archive, Backend backend, int outputLimit) throws IOException {
        if (archive.length < FIXED_HEADER_BYTES) {
            throw new IOException("Missing Huffman header.");
        }
        ByteBuffer header = ByteBuffer.wrap(archive);
        if (header.getInt() != MAGIC) {
            throw new IOException("Invalid Huffman signature.");
        }
        if (Byte.toUnsignedInt(header.get()) != VERSION) {
            throw new IOException("Unsupported Huffman archive version.");
        }

        int outputLength = header.getInt();
        if (outputLength > outputLimit) throw new IOException("Restored file exceeds the 16 MiB demo limit.");
        int symbols = Short.toUnsignedInt(header.getShort());
        if (outputLength < 0 || symbols > ALPHABET_SIZE
                || header.remaining() < FREQUENCY_ENTRY_BYTES * symbols + Integer.BYTES) {
            throw new IOException("Invalid Huffman header lengths.");
        }

        long[] frequencies = new long[ALPHABET_SIZE];
        long totalFrequency = 0;
        int previousSymbol = -1;
        for (int i = 0; i < symbols; i++) {
            int symbol = Byte.toUnsignedInt(header.get());
            int frequency = header.getInt();
            if (symbol <= previousSymbol || frequency <= 0) {
                throw new IOException("Invalid Huffman frequency table.");
            }
            frequencies[symbol] = frequency;
            totalFrequency += frequency;
            previousSymbol = symbol;
        }
        if (totalFrequency != outputLength) {
            throw new IOException("Frequencies do not match the original byte count.");
        }

        int expectedCrc = header.getInt();
        Node root = buildTree(frequencies, backend);
        long bitCount = encodedBitCount(frequencies, buildCodes(root));
        if (header.remaining() != bytesForBits(bitCount)) {
            throw new IOException("Huffman payload length does not match the frequency table.");
        }
        int endBits = (int) (bitCount % 8);
        if (endBits != 0 && (archive[archive.length - 1] & (0xff >>> endBits)) != 0) {
            throw new IOException("Huffman padding bits must be zero.");
        }

        // Every byte uses at least one bit, so validated payload size bounds this allocation.
        byte[] output = new byte[outputLength];
        if (root != null) {
            decodePayload(archive, header.position(), bitCount, root, frequencies, output);
        }
        if (crc32(output) != expectedCrc) {
            throw new IOException("Huffman checksum does not match the restored bytes.");
        }
        return output;
    }

    private static long[] countFrequencies(byte[] input) {
        long[] frequencies = new long[ALPHABET_SIZE];
        for (byte value : input) {
            frequencies[Byte.toUnsignedInt(value)]++;
        }
        return frequencies;
    }

    private static Node buildTree(long[] frequencies, Backend backend) {
        PriorityQueues.MinQueue<Node> queue = PriorityQueues.create(
                Objects.requireNonNull(backend, "backend"), NODE_ORDER, frequencies.length);
        for (int symbol = 0; symbol < frequencies.length; symbol++) {
            if (frequencies[symbol] > 0) {
                queue.add(new Node(frequencies[symbol], symbol, null, null));
            }
        }
        while (queue.size() > 1) {
            Node left = queue.removeMin();
            Node right = queue.removeMin();
            queue.add(new Node(left.weight + right.weight, Math.min(left.minimumSymbol, right.minimumSymbol),
                    left, right));
        }
        return queue.size() == 0 ? null : queue.removeMin();
    }

    private static byte[][] buildCodes(Node root) {
        byte[][] codes = new byte[ALPHABET_SIZE][];
        if (root != null) {
            visitCode(root, new byte[ALPHABET_SIZE], 0, codes);
        }
        return codes;
    }

    private static void visitCode(Node node, byte[] path, int depth, byte[][] codes) {
        if (node.isLeaf()) {
            // A one-symbol tree uses code 0, with length 1.
            codes[node.minimumSymbol] = depth == 0 ? new byte[1] : Arrays.copyOf(path, depth);
            return;
        }
        path[depth] = 0;
        visitCode(node.left, path, depth + 1, codes);
        path[depth] = 1;
        visitCode(node.right, path, depth + 1, codes);
    }

    private static long encodedBitCount(long[] frequencies, byte[][] codes) {
        long bitCount = 0;
        for (int symbol = 0; symbol < frequencies.length; symbol++) {
            if (frequencies[symbol] > 0) {
                bitCount += frequencies[symbol] * codes[symbol].length;
            }
        }
        return bitCount;
    }

    private static long bytesForBits(long bits) {
        return (bits + 7) / 8;
    }

    private static void decodePayload(byte[] archive, int offset, long bitCount, Node root,
                                      long[] remaining, byte[] output) throws IOException {
        if (root.isLeaf()) {
            for (int index = offset; index < archive.length; index++) {
                if (archive[index] != 0) {
                    throw new IOException("Invalid bit in one-symbol Huffman payload.");
                }
            }
            Arrays.fill(output, (byte) root.minimumSymbol);
            return;
        }

        Node current = root;
        int outputIndex = 0;
        for (long bitIndex = 0; bitIndex < bitCount; bitIndex++) {
            int value = archive[offset + (int) (bitIndex / 8)];
            boolean right = (value & (0x80 >>> (bitIndex % 8))) != 0;
            current = right ? current.right : current.left;
            if (current.isLeaf()) {
                int symbol = current.minimumSymbol;
                if (outputIndex == output.length || remaining[symbol] == 0) {
                    throw new IOException("Decoded symbols exceed the expected frequencies.");
                }
                output[outputIndex++] = (byte) symbol;
                remaining[symbol]--;
                current = root;
            }
        }
        if (outputIndex != output.length || current != root) {
            throw new IOException("Huffman payload ended before all bytes were restored.");
        }
    }

    private static int crc32(byte[] input) {
        CRC32 crc = new CRC32();
        crc.update(input);
        return (int) crc.getValue();
    }
}
