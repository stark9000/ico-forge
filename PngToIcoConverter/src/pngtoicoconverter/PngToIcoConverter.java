package pngtoicoconverter;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;

/**
 * PngToIcoConverter
 *
 * Java 8 Swing application with two tabs: 1) "PNG -> ICO" - pick a PNG, preview
 * it, choose sizes, export a multi-resolution .ico 2) "ICO Viewer" - open any
 * .ico file and preview every embedded resolution it contains, along with
 * format/bit-depth and byte-size info per entry.
 *
 * ICO write strategy: each chosen size is stored as a PNG-compressed image
 * inside the ICO container (the "PNG ICO" format supported since Windows
 * Vista).
 *
 * ICO read strategy: each directory entry's image data is either a plain
 * embedded PNG (detected via the PNG signature) or a classic DIB
 * (BMP-without-file-header). DIB entries are decoded by hand (supports
 * 1/4/8/24/32 bpp, BI_RGB only) including the AND transparency mask, since
 * javax.imageio's BMP reader does not understand the icon's doubled-height /
 * mask layout.
 */
public class PngToIcoConverter extends JFrame {

    /**
     * Remembers the last folder used in any file chooser (open PNG, save ICO,
     * open ICO), persisted across runs.
     */
    private static final class LastDir {

        private static final Preferences PREFS = Preferences.userNodeForPackage(PngToIcoConverter.class);
        private static final String KEY = "lastDirectory";

        static void apply(JFileChooser chooser) {
            String path = PREFS.get(KEY, null);
            if (path != null) {
                File dir = new File(path);
                if (dir.isDirectory()) {
                    chooser.setCurrentDirectory(dir);
                }
            }
        }

        static void remember(File selected) {
            File dir = selected.isDirectory() ? selected : selected.getParentFile();
            if (dir != null) {
                PREFS.put(KEY, dir.getAbsolutePath());
            }
        }
    }

    public PngToIcoConverter() {
        super("PNG / ICO Tool");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("PNG \u2192 ICO", new ConverterPanel());
        tabs.addTab("ICO Viewer", new IcoViewerPanel());
        setContentPane(tabs);

        setSize(620, 680);
        setLocationRelativeTo(null);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            new PngToIcoConverter().setVisible(true);
        });
    }

    // =====================================================================
    //  Tab 1: PNG -> ICO converter
    // =====================================================================
    private static class ConverterPanel extends JPanel {

        private static final int[] AVAILABLE_SIZES = {16, 24, 32, 48, 64, 128, 256};

        private BufferedImage sourceImage;
        private File sourceFile;

        private final JLabel previewLabel = new JLabel("No image loaded", SwingConstants.CENTER);
        private final JLabel fileLabel = new JLabel("No file selected");
        private final JLabel statusLabel = new JLabel(" ");
        private final Map<Integer, JCheckBox> sizeChecks = new LinkedHashMap<>();
        private final JButton convertButton = new JButton("Convert to ICO\u2026");

        ConverterPanel() {
            setLayout(new BorderLayout(10, 10));
            setBorder(new EmptyBorder(10, 10, 10, 10));

            add(buildTopPanel(), BorderLayout.NORTH);
            add(buildPreviewPanel(), BorderLayout.CENTER);
            add(buildBottomPanel(), BorderLayout.SOUTH);
        }

        private JPanel buildTopPanel() {
            JPanel panel = new JPanel(new BorderLayout(8, 8));
            JButton chooseButton = new JButton("Choose PNG\u2026");
            chooseButton.addActionListener(this::onChoosePng);
            panel.add(chooseButton, BorderLayout.WEST);
            fileLabel.setBorder(new EmptyBorder(4, 4, 4, 4));
            panel.add(fileLabel, BorderLayout.CENTER);
            return panel;
        }

        private JPanel buildPreviewPanel() {
            JPanel panel = new JPanel(new BorderLayout());
            panel.setBorder(BorderFactory.createTitledBorder("Preview"));
            previewLabel.setPreferredSize(new Dimension(400, 300));
            previewLabel.setVerticalAlignment(SwingConstants.CENTER);
            JScrollPane scroll = new JScrollPane(previewLabel);
            panel.add(scroll, BorderLayout.CENTER);
            return panel;
        }

        private JPanel buildBottomPanel() {
            JPanel outer = new JPanel(new BorderLayout(8, 8));

            JPanel sizesPanel = new JPanel(new GridLayout(0, 4, 4, 4));
            sizesPanel.setBorder(BorderFactory.createTitledBorder("Sizes to include"));
            for (int size : AVAILABLE_SIZES) {
                JCheckBox cb = new JCheckBox(size + "x" + size, size == 16 || size == 32 || size == 48 || size == 256);
                sizeChecks.put(size, cb);
                sizesPanel.add(cb);
            }
            outer.add(sizesPanel, BorderLayout.NORTH);

            convertButton.setEnabled(false);
            convertButton.addActionListener(this::onConvert);
            JPanel actionRow = new JPanel(new BorderLayout());
            actionRow.add(convertButton, BorderLayout.EAST);
            outer.add(actionRow, BorderLayout.CENTER);

            statusLabel.setBorder(new EmptyBorder(4, 4, 4, 4));
            outer.add(statusLabel, BorderLayout.SOUTH);

            return outer;
        }

        private void onChoosePng(ActionEvent e) {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileFilter(new FileNameExtensionFilter("PNG images", "png"));
            LastDir.apply(chooser);
            int result = chooser.showOpenDialog(this);
            if (result != JFileChooser.APPROVE_OPTION) {
                return;
            }

            File file = chooser.getSelectedFile();
            LastDir.remember(file);
            try {
                BufferedImage img = ImageIO.read(file);
                if (img == null) {
                    throw new IOException("File does not appear to be a readable image.");
                }
                sourceImage = img;
                sourceFile = file;
                fileLabel.setText(file.getName() + "  (" + img.getWidth() + "\u00d7" + img.getHeight() + ")");
                updatePreview();
                convertButton.setEnabled(true);
                statusLabel.setText(" ");
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this,
                        "Could not load PNG:\n" + ex.getMessage(),
                        "Load error", JOptionPane.ERROR_MESSAGE);
            }
        }

        private void updatePreview() {
            if (sourceImage == null) {
                return;
            }
            int maxDim = 300;
            int w = sourceImage.getWidth();
            int h = sourceImage.getHeight();
            double scale = Math.min(1.0, maxDim / (double) Math.max(w, h));
            int sw = Math.max(1, (int) Math.round(w * scale));
            int sh = Math.max(1, (int) Math.round(h * scale));

            BufferedImage scaled = scaleImage(sourceImage, sw, sh);
            previewLabel.setIcon(new ImageIcon(scaled));
            previewLabel.setText(null);
        }

        private void onConvert(ActionEvent e) {
            List<Integer> chosenSizes = new ArrayList<>();
            for (Map.Entry<Integer, JCheckBox> entry : sizeChecks.entrySet()) {
                if (entry.getValue().isSelected()) {
                    chosenSizes.add(entry.getKey());
                }
            }
            if (chosenSizes.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Select at least one size.", "No sizes chosen", JOptionPane.WARNING_MESSAGE);
                return;
            }

            JFileChooser saveChooser = new JFileChooser();
            saveChooser.setFileFilter(new FileNameExtensionFilter("Icon files", "ico"));
            LastDir.apply(saveChooser);
            String suggested = sourceFile != null
                    ? stripExtension(sourceFile.getName()) + ".ico"
                    : "icon.ico";
            saveChooser.setSelectedFile(new File(suggested));

            int result = saveChooser.showSaveDialog(this);
            if (result != JFileChooser.APPROVE_OPTION) {
                return;
            }

            File outFile = saveChooser.getSelectedFile();
            LastDir.remember(outFile);
            if (!outFile.getName().toLowerCase(Locale.ROOT).endsWith(".ico")) {
                outFile = new File(outFile.getParentFile(), outFile.getName() + ".ico");
            }

            if (outFile.exists()) {
                Object[] options = {"Overwrite", "Auto-rename", "Cancel"};
                int choice = JOptionPane.showOptionDialog(this,
                        "\"" + outFile.getName() + "\" already exists in this folder.\nWhat would you like to do?",
                        "File already exists",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.WARNING_MESSAGE,
                        null, options, options[0]);

                if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) {
                    return; // Cancel
                } else if (choice == 1) {
                    outFile = uniqueFile(outFile); // Auto-rename
                }
                // choice == 0 -> Overwrite: keep outFile as-is
            }

            try {
                Collections.sort(chosenSizes);
                writeIco(sourceImage, chosenSizes, outFile);

                StringBuilder sizesText = new StringBuilder();
                for (int i = 0; i < chosenSizes.size(); i++) {
                    if (i > 0) {
                        sizesText.append(", ");
                    }
                    sizesText.append(chosenSizes.get(i));
                }
                long fileLen = outFile.length();
                statusLabel.setText("<html>Saved: " + outFile.getAbsolutePath()
                        + "<br>Embedded sizes: " + sizesText + "  &nbsp;|&nbsp;  "
                        + chosenSizes.size() + " image(s), " + formatBytes(fileLen) + "</html>");
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this,
                        "Could not write ICO:\n" + ex.getMessage(),
                        "Save error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // =====================================================================
    //  Tab 2: ICO viewer
    // =====================================================================
    private static class IcoViewerPanel extends JPanel {

        private final JLabel summaryLabel = new JLabel(" ");
        private final JPanel grid = new JPanel(new GridLayout(0, 4, 10, 10));

        IcoViewerPanel() {
            setLayout(new BorderLayout(10, 10));
            setBorder(new EmptyBorder(10, 10, 10, 10));

            JButton openButton = new JButton("Open ICO\u2026");
            openButton.addActionListener(this::onOpen);
            JPanel top = new JPanel(new BorderLayout(8, 8));
            top.add(openButton, BorderLayout.WEST);
            summaryLabel.setBorder(new EmptyBorder(4, 4, 4, 4));
            top.add(summaryLabel, BorderLayout.CENTER);
            add(top, BorderLayout.NORTH);

            JPanel gridHolder = new JPanel(new BorderLayout());
            gridHolder.add(grid, BorderLayout.NORTH); // keep cards top-aligned, not stretched
            JScrollPane scroll = new JScrollPane(gridHolder);
            scroll.setBorder(BorderFactory.createTitledBorder("Embedded images"));
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            add(scroll, BorderLayout.CENTER);
        }

        private void onOpen(ActionEvent e) {
            JFileChooser chooser = new JFileChooser();
            chooser.setFileFilter(new FileNameExtensionFilter("Icon files", "ico"));
            LastDir.apply(chooser);
            int result = chooser.showOpenDialog(this);
            if (result != JFileChooser.APPROVE_OPTION) {
                return;
            }

            File file = chooser.getSelectedFile();
            LastDir.remember(file);
            try {
                byte[] bytes = Files.readAllBytes(file.toPath());
                List<IconEntry> entries = parseIco(bytes);
                entries.sort(Comparator.comparingInt((IconEntry en) -> en.width));

                grid.removeAll();
                int cols = Math.max(1, Math.min(4, entries.size()));
                grid.setLayout(new GridLayout(0, cols, 10, 10));
                for (IconEntry entry : entries) {
                    grid.add(buildEntryCard(entry));
                }
                grid.revalidate();
                grid.repaint();

                long okCount = entries.stream().filter(en -> en.image != null).count();
                summaryLabel.setText("<html>" + file.getName()
                        + " &nbsp;|&nbsp; " + entries.size() + " image(s) embedded, "
                        + okCount + " decoded OK"
                        + " &nbsp;|&nbsp; file size " + formatBytes(bytes.length) + "</html>");
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this,
                        "Could not read ICO:\n" + ex.getMessage(),
                        "Open error", JOptionPane.ERROR_MESSAGE);
            }
        }

        private static JPanel buildEntryCard(IconEntry entry) {
            JPanel card = new JPanel(new BorderLayout(4, 4));
            card.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Color.LIGHT_GRAY),
                    new EmptyBorder(6, 6, 6, 6)));

            CheckerPreview preview = new CheckerPreview(entry.image);
            preview.setPreferredSize(new Dimension(120, 120));
            card.add(preview, BorderLayout.CENTER);

            String dims = entry.width + "\u00d7" + entry.height;
            String fmt = entry.isPng ? "PNG" : (entry.bitCount > 0 ? entry.bitCount + "-bit BMP" : "BMP");
            String sizeStr = formatBytes(entry.dataLength);

            String text = entry.error != null
                    ? "<html><div style='text-align:center'><b>" + dims + "</b><br>"
                    + "<font color='red'>" + entry.error + "</font></div></html>"
                    : "<html><div style='text-align:center'><b>" + dims + "</b><br>"
                    + fmt + ", " + sizeStr + "</div></html>";

            JLabel label = new JLabel(text, SwingConstants.CENTER);
            card.add(label, BorderLayout.SOUTH);
            return card;
        }
    }

    /**
     * Draws a transparency checkerboard behind an (optionally null/undecodable)
     * image, scaled to fit without upscaling.
     */
    private static class CheckerPreview extends JPanel {

        private final BufferedImage image;

        CheckerPreview(BufferedImage image) {
            this.image = image;
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int tile = 8;
            for (int y = 0; y < getHeight(); y += tile) {
                for (int x = 0; x < getWidth(); x += tile) {
                    boolean even = ((x / tile) + (y / tile)) % 2 == 0;
                    g.setColor(even ? new Color(235, 235, 235) : new Color(205, 205, 205));
                    g.fillRect(x, y, tile, tile);
                }
            }
            if (image == null) {
                g.setColor(Color.RED.darker());
                int m = 16;
                g.drawLine(m, m, getWidth() - m, getHeight() - m);
                g.drawLine(getWidth() - m, m, m, getHeight() - m);
                return;
            }
            int iw = image.getWidth();
            int ih = image.getHeight();
            int maxDim = Math.min(getWidth(), getHeight()) - 8;
            double scale = Math.min(1.0, maxDim / (double) Math.max(iw, ih));
            int dw = Math.max(1, (int) Math.round(iw * scale));
            int dh = Math.max(1, (int) Math.round(ih * scale));
            int dx = (getWidth() - dw) / 2;
            int dy = (getHeight() - dh) / 2;
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(image, dx, dy, dw, dh, null);
        }
    }

    // ---- ICO parsing (read side) ----
    private static class IconEntry {

        int width, height, colorCount, planes, bitCount;
        int dataLength, dataOffset;
        boolean isPng;
        BufferedImage image;
        String error;
    }

    private static List<IconEntry> parseIco(byte[] bytes) throws IOException {
        if (bytes.length < 6) {
            throw new IOException("File too small to be a valid ICO.");
        }
        int type = readLE16(bytes, 2);
        int count = readLE16(bytes, 4);
        if (type != 1) {
            throw new IOException(type == 2
                    ? "This is a CUR (cursor) file, not an ICO file."
                    : "Not a recognized ICO file (type=" + type + ").");
        }
        if (count <= 0 || count > 1024) {
            throw new IOException("Unexpected image count in header: " + count);
        }

        List<IconEntry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int entryOff = 6 + i * 16;
            if (entryOff + 16 > bytes.length) {
                throw new IOException("Truncated ICO directory.");
            }

            IconEntry entry = new IconEntry();
            int w = bytes[entryOff] & 0xFF;
            int h = bytes[entryOff + 1] & 0xFF;
            entry.width = (w == 0) ? 256 : w;
            entry.height = (h == 0) ? 256 : h;
            entry.colorCount = bytes[entryOff + 2] & 0xFF;
            entry.planes = readLE16(bytes, entryOff + 4);
            entry.bitCount = readLE16(bytes, entryOff + 6);
            entry.dataLength = readLE32(bytes, entryOff + 8);
            entry.dataOffset = readLE32(bytes, entryOff + 12);

            if (entry.dataOffset < 0 || entry.dataLength < 0
                    || entry.dataOffset + entry.dataLength > bytes.length
                    || entry.dataLength == 0) {
                entry.error = "Data out of file bounds";
                entries.add(entry);
                continue;
            }

            byte[] data = Arrays.copyOfRange(bytes, entry.dataOffset, entry.dataOffset + entry.dataLength);
            try {
                if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
                    entry.isPng = true;
                    entry.image = ImageIO.read(new ByteArrayInputStream(data));
                    if (entry.image == null) {
                        entry.error = "Could not decode embedded PNG";
                    }
                } else {
                    entry.image = decodeDib(data, entry.width, entry.height);
                    if (entry.image == null) {
                        entry.error = "Unsupported BMP/DIB compression";
                    } else if (entry.bitCount == 0) {
                        entry.bitCount = readLE16(data, 14);
                    }
                }
            } catch (Exception ex) {
                entry.error = "Decode error: " + ex.getMessage();
            }
            entries.add(entry);
        }
        return entries;
    }

    /**
     * Decodes a classic ICO-embedded DIB (BITMAPINFOHEADER + optional palette +
     * XOR pixel data + 1bpp AND mask) into an ARGB BufferedImage. Only
     * uncompressed (BI_RGB) 1/4/8/24/32 bpp images are supported, which covers
     * essentially all real-world icon files.
     */
    private static BufferedImage decodeDib(byte[] data, int entryWidth, int entryHeight) {
        if (data.length < 40) {
            return null;
        }
        int biSize = readLE32(data, 0);
        int bitCount = readLE16(data, 14);
        int compression = readLE32(data, 16);
        int clrUsed = readLE32(data, 32);
        if (compression != 0) {
            return null; // only BI_RGB supported
        }
        if (bitCount != 1 && bitCount != 4 && bitCount != 8 && bitCount != 24 && bitCount != 32) {
            return null;
        }

        int width = entryWidth;
        int height = entryHeight;

        int paletteColors = (bitCount <= 8) ? (clrUsed > 0 ? clrUsed : (1 << bitCount)) : 0;
        int paletteOffset = biSize;
        int[] palette = new int[paletteColors];
        for (int i = 0; i < paletteColors; i++) {
            int off = paletteOffset + i * 4;
            if (off + 3 >= data.length) {
                break;
            }
            int b = data[off] & 0xFF, g = data[off + 1] & 0xFF, r = data[off + 2] & 0xFF;
            palette[i] = (0xFF << 24) | (r << 16) | (g << 8) | b;
        }
        int pixelOffset = paletteOffset + paletteColors * 4;

        int xorRowBytes = ((bitCount * width + 31) / 32) * 4;
        int andRowBytes = ((width + 31) / 32) * 4;

        if (pixelOffset + (long) xorRowBytes * height > data.length) {
            return null;
        }

        int[][] argb = new int[height][width];
        boolean anyAlpha = false;

        for (int row = 0; row < height; row++) {
            int srcRow = height - 1 - row; // DIB rows are bottom-up
            int rowStart = pixelOffset + srcRow * xorRowBytes;
            for (int col = 0; col < width; col++) {
                int value;
                switch (bitCount) {
                    case 32: {
                        int off = rowStart + col * 4;
                        int b = data[off] & 0xFF, g = data[off + 1] & 0xFF, r = data[off + 2] & 0xFF, a = data[off + 3] & 0xFF;
                        if (a != 0) {
                            anyAlpha = true;
                        }
                        value = (a << 24) | (r << 16) | (g << 8) | b;
                        break;
                    }
                    case 24: {
                        int off = rowStart + col * 3;
                        int b = data[off] & 0xFF, g = data[off + 1] & 0xFF, r = data[off + 2] & 0xFF;
                        value = (0xFF << 24) | (r << 16) | (g << 8) | b;
                        break;
                    }
                    case 8: {
                        int idx = data[rowStart + col] & 0xFF;
                        value = idx < palette.length ? palette[idx] : 0xFF000000;
                        break;
                    }
                    case 4: {
                        int b = data[rowStart + col / 2] & 0xFF;
                        int idx = (col % 2 == 0) ? (b >> 4) & 0xF : b & 0xF;
                        value = idx < palette.length ? palette[idx] : 0xFF000000;
                        break;
                    }
                    case 1: {
                        int b = data[rowStart + col / 8] & 0xFF;
                        int idx = (b >> (7 - (col % 8))) & 0x1;
                        value = idx < palette.length ? palette[idx] : 0xFF000000;
                        break;
                    }
                    default:
                        value = 0xFFFF00FF; // unreachable, bitCount validated above
                }
                argb[row][col] = value;
            }
        }

        // Apply the AND mask for transparency, unless we already have real alpha from a 32bpp image.
        int andOffset = pixelOffset + xorRowBytes * height;
        boolean haveAndMask = andOffset < data.length;
        if (haveAndMask && (bitCount != 32 || !anyAlpha)) {
            for (int row = 0; row < height; row++) {
                int srcRow = height - 1 - row;
                int rowStart = andOffset + srcRow * andRowBytes;
                for (int col = 0; col < width; col++) {
                    int byteOff = rowStart + col / 8;
                    if (byteOff >= data.length) {
                        continue;
                    }
                    int b = data[byteOff] & 0xFF;
                    int bit = (b >> (7 - (col % 8))) & 0x1;
                    if (bit == 1) {
                        argb[row][col] = argb[row][col] & 0x00FFFFFF; // mask -> fully transparent
                    }
                }
            }
        }

        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                img.setRGB(col, row, argb[row][col]);
            }
        }
        return img;
    }

    // ---- ICO writing (write side) ----
    private static void writeIco(BufferedImage source, List<Integer> sizes, File outFile) throws IOException {
        List<byte[]> pngBlobs = new ArrayList<>();
        for (int size : sizes) {
            BufferedImage resized = scaleImage(source, size, size);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(resized, "png", baos);
            pngBlobs.add(baos.toByteArray());
        }

        int entryCount = sizes.size();
        int offset = 6 + 16 * entryCount;

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)))) {
            writeLE16(out, 0);
            writeLE16(out, 1);
            writeLE16(out, entryCount);

            for (int i = 0; i < entryCount; i++) {
                int size = sizes.get(i);
                byte[] blob = pngBlobs.get(i);
                int dim = (size >= 256) ? 0 : size;

                out.writeByte(dim);
                out.writeByte(dim);
                out.writeByte(0);
                out.writeByte(0);
                writeLE16(out, 1);
                writeLE16(out, 32);
                writeLE32(out, blob.length);
                writeLE32(out, offset);
                offset += blob.length;
            }

            for (byte[] blob : pngBlobs) {
                out.write(blob);
            }
        }
    }

    // ---- shared helpers ----
    private static BufferedImage scaleImage(BufferedImage src, int w, int h) {
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return dst;
    }

    private static void writeLE16(DataOutputStream out, int value) throws IOException {
        out.writeByte(value & 0xFF);
        out.writeByte((value >> 8) & 0xFF);
    }

    private static void writeLE32(DataOutputStream out, int value) throws IOException {
        out.writeByte(value & 0xFF);
        out.writeByte((value >> 8) & 0xFF);
        out.writeByte((value >> 16) & 0xFF);
        out.writeByte((value >> 24) & 0xFF);
    }

    private static int readLE16(byte[] d, int off) {
        return (d[off] & 0xFF) | ((d[off + 1] & 0xFF) << 8);
    }

    private static int readLE32(byte[] d, int off) {
        return (d[off] & 0xFF) | ((d[off + 1] & 0xFF) << 8) | ((d[off + 2] & 0xFF) << 16) | ((d[off + 3] & 0xFF) << 24);
    }

    private static File uniqueFile(File file) {
        File parent = file.getParentFile();
        String name = file.getName();
        String base = stripExtension(name);
        String ext = name.length() > base.length() ? name.substring(base.length()) : ""; // includes the dot, e.g. ".ico"

        int n = 1;
        File candidate;
        do {
            candidate = new File(parent, base + " (" + n + ")" + ext);
            n++;
        } while (candidate.exists());
        return candidate;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.ROOT, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        return String.format(Locale.ROOT, "%.2f MB", mb);
    }
}
