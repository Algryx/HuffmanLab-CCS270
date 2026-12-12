# Huffman Lab | CCS270 Topic 6

Extract the ZIP to a new folder, then open **HuffmanLab** with **File → Open** in IntelliJ IDEA. Select JDK 21 if requested and run **Huffman Lab** or **Main.main()**.

Demo: choose `sample/demo.txt`, select a tree builder, click **Compress**, then click **Decompress**. Compression automatically selects the newly saved archive for the next step. The app saves the archive and restored file beside the input without replacing existing files. Use a fresh test directory to repeat the demo with the same file names. Original and restored files are limited to 16 MiB.

The table shows bytes read, bytes written, and elapsed seconds and milliseconds. A Swing timer refreshes elapsed time while work runs in the background. The final time is measured using `System.nanoTime()` from clicking the operation through saving the result; it includes file reading and writing. After both operations on the same archive with the same tree builder, the GUI reports the absolute elapsed-time difference and which operation was faster.

- `Main.java`: GUI, file I/O and timing.
- `HuffmanCodec.java`: encoding, decoding and archive validation.
- `PriorityQueues.java`: binary min-heap and sorted linked list.

No separate metrics program or console setup. This GUI comparison is for a live demonstration, not a substitute for the repeated trials required for the separate course report.
