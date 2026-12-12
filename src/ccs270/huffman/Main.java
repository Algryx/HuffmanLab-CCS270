package ccs270.huffman;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

public final class Main {
    private static final int MAX_INPUT = 16 * 1024 * 1024;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame window = new JFrame("Huffman Lab | CCS270");
            window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            window.setContentPane(createPanel());
            window.setSize(715, 345);
            window.setLocationRelativeTo(null);
            window.setVisible(true);
        });
    }

    static JPanel createPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JTextField file = new JTextField();
        file.setEditable(false);
        JButton browse = new JButton("Choose file");
        JComboBox<String> method = new JComboBox<>(new String[]{"Binary Min-Heap", "Sorted Linked List"});
        JButton compress = new JButton("Compress");
        JButton decompress = new JButton("Decompress");
        JLabel status = new JLabel("Choose a file and a tree builder. Elapsed time includes file I/O.");
        JLabel difference = new JLabel("Difference: run both operations on the same .huff archive.");
        JTextArea details = new JTextArea(2, 30);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);

        DefaultTableModel model = new DefaultTableModel(
                new Object[][]{{"Compression", "—", "—", "—", "—"},
                               {"Decompression", "—", "—", "—", "—"}},
                new String[]{"Operation", "Input (bytes)", "Output (bytes)", "Elapsed", "Tree builder"}) {
            public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model);
        table.setRowHeight(25);
        JScrollPane rows = new JScrollPane(table);
        rows.setPreferredSize(new java.awt.Dimension(650, 77));

        JPanel input = new JPanel(new BorderLayout(8, 0));
        input.add(file);
        input.add(browse, BorderLayout.EAST);
        JPanel buttons = new JPanel(new GridLayout(1, 3, 8, 0));
        buttons.add(method);
        buttons.add(compress);
        buttons.add(decompress);
        JPanel top = new JPanel(new GridLayout(3, 1, 0, 8));
        top.add(input);
        top.add(buttons);
        top.add(status);
        JPanel summary = new JPanel(new BorderLayout(0, 8));
        summary.add(rows, BorderLayout.NORTH);
        summary.add(difference, BorderLayout.SOUTH);
        panel.add(top, BorderLayout.NORTH);
        panel.add(summary, BorderLayout.CENTER);
        panel.add(new JScrollPane(details), BorderLayout.SOUTH);

        browse.addActionListener(event -> {
            JFileChooser chooser = new JFileChooser();
            if (chooser.showOpenDialog(panel) == JFileChooser.APPROVE_OPTION) {
                file.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });

        Result[] latest = new Result[2];
        JComponent[] controls = {browse, method, compress, decompress};
        Consumer<Boolean> run = packing -> {
            if (file.getText().isBlank()) {
                status.setText("Choose a file first.");
                return;
            }
            Path path = Path.of(file.getText());
            var backend = method.getSelectedIndex() == 0
                    ? HuffmanCodec.Backend.HEAP : HuffmanCodec.Backend.SORTED_LIST;
            int row = packing ? 0 : 1;
            String doing = packing ? "Compressing" : "Decompressing";
            for (JComponent control : controls) control.setEnabled(false);
            status.setText(doing + "... 0.000 s");
            details.setText("");
            long start = System.nanoTime();
            Timer timer = new Timer(100, tick ->
                    status.setText(doing + "... " + formatTime(System.nanoTime() - start)));
            timer.start();

            new SwingWorker<Result, Void>() {
                protected Result doInBackground() throws IOException {
                    return runFile(path, packing, backend, start);
                }

                protected void done() {
                    timer.stop();
                    try {
                        Result result = get();
                        latest[row] = result;
                        model.setValueAt(formatBytes(result.bytesIn()), row, 1);
                        model.setValueAt(formatBytes(result.bytesOut()), row, 2);
                        model.setValueAt(formatTime(result.elapsed()), row, 3);
                        model.setValueAt(result.builder(), row, 4);
                        status.setText((packing ? "Compression" : "Decompression")
                                + " finished in " + formatTime(result.elapsed()) + " (includes file I/O).");
                        details.setText("Saved: " + result.target());
                        difference.setText(compare(latest[0], latest[1]));
                        // After compression, Decompress is ready for the saved archive.
                        if (packing) file.setText(result.target().toString());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        status.setText("Interrupted.");
                    } catch (ExecutionException e) {
                        status.setText("Operation failed.");
                        details.setText(e.getCause().getMessage());
                    } finally {
                        for (JComponent control : controls) control.setEnabled(true);
                    }
                }
            }.execute();
        };
        compress.addActionListener(event -> run.accept(true));
        decompress.addActionListener(event -> run.accept(false));
        return panel;
    }

    private static String formatTime(long nanos) {
        return String.format(Locale.ROOT, "%.3f s (%.2f ms)", nanos / 1_000_000_000.0, nanos / 1_000_000.0);
    }

    private static String formatBytes(int bytes) {
        return String.format(Locale.ROOT, "%,d", bytes);
    }

    static String compare(Result compress, Result decompress) {
        if (compress == null || decompress == null || !compress.archive().equals(decompress.archive())) {
            return "Difference: run both operations on the same .huff archive.";
        }
        if (!compress.builder().equals(decompress.builder())) {
            return "Difference: select the same tree builder for a fair comparison.";
        }
        long delta = compress.elapsed() - decompress.elapsed();
        return "Difference: " + formatTime(Math.abs(delta))
                + (delta == 0 ? " (equal)" : delta < 0 ? " | Compression faster" : " | Decompression faster");
    }

    static Result runFile(Path inputPath, boolean packing, HuffmanCodec.Backend backend, long start)
            throws IOException {
        Path path = inputPath.toAbsolutePath().normalize();
        int limit = packing ? MAX_INPUT : MAX_INPUT + 15 + 5 * 256;
        byte[] input;
        try (InputStream stream = Files.newInputStream(path)) {
            input = stream.readNBytes(limit + 1);
        }
        if (input.length > limit) throw new IOException("Input exceeds the 16 MiB demo limit.");
        byte[] output = packing ? HuffmanCodec.compress(input, backend)
                : HuffmanCodec.decompress(input, backend, MAX_INPUT);

        String filename = path.getFileName().toString();
        String outputName;
        if (packing) {
            outputName = filename + ".huff";
        } else {
            String original = filename.endsWith(".huff") ? filename.substring(0, filename.length() - 5) : filename;
            int dot = original.lastIndexOf('.');
            outputName = dot > 0 ? original.substring(0, dot) + "-restored" + original.substring(dot)
                                 : original + "-restored";
        }
        Path target = path.resolveSibling(outputName);
        Path temporary = Files.createTempFile(target.getParent(), ".huffman-", ".tmp");
        try {
            Files.write(temporary, output);
            Files.move(temporary, target); // No overwrite.
        } finally {
            Files.deleteIfExists(temporary);
        }
        long elapsed = System.nanoTime() - start;
        String builder = backend == HuffmanCodec.Backend.HEAP ? "Binary Min-Heap" : "Sorted Linked List";
        return new Result(packing ? target : path, target, builder, input.length, output.length, elapsed);
    }

    record Result(Path archive, Path target, String builder, int bytesIn, int bytesOut, long elapsed) {}
}
