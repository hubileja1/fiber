/*
 * Copyright 2026 The Fiber contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.fiber.installer;

import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.io.File;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.border.EmptyBorder;
import javax.swing.event.HyperlinkEvent;

import net.fabricmc.installer.launcher.MojangLauncherHelperWrapper;
import net.fabricmc.installer.util.InstallerProgress;
import net.fabricmc.installer.util.NoopCaret;
import net.fabricmc.installer.util.Utils;

/**
 * The installer window: one client form, laid out like the classic installer
 * (labels on the left, controls on the right, centred options below).
 */
@SuppressWarnings("serial")
public final class InstallerWindow extends JFrame implements InstallerProgress {
	/** Size of the reference installer window. */
	static final int WINDOW_WIDTH = 463;
	static final int WINDOW_HEIGHT = 324;
	private static final int TOP_PADDING = 24;
	private static final int ROW_GAP = 22;
	private static final String FABRIC_API_URL = "https://modrinth.com/mod/fabric-api";

	private final EmbeddedFiles files;
	private MinecraftVersions versions;
	private List<Image> icons;

	private JComboBox<String> gameVersionComboBox;
	private JCheckBox snapshotCheckBox;
	private JComboBox<String> loaderVersionComboBox;
	private JTextField installLocation;
	private JCheckBox createProfile;
	private JLabel statusLabel;
	private JButton installButton;

	InstallerWindow(EmbeddedFiles files) {
		super(Main.TITLE);
		this.files = files;

		setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		setContentPane(buildForm());
		applyIcons();
	}

	public static void start() throws Exception {
		UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		EmbeddedFiles files = EmbeddedFiles.load();

		SwingUtilities.invokeLater(() -> {
			InstallerWindow window = new InstallerWindow(files);
			window.pack();
			window.setMinimumSize(window.getPreferredSize());
			window.setSize(Math.max(WINDOW_WIDTH, window.getPreferredSize().width), Math.max(WINDOW_HEIGHT, window.getPreferredSize().height));
			window.setLocationRelativeTo(null);
			window.setVisible(true);
			window.loadVersions();
		});
	}

	/**
	 * Mirrors the classic installer: every row is centred on its own (labels are not
	 * aligned in a column), controls keep their natural size and rows are evenly spaced.
	 */
	private JPanel buildForm() {
		JPanel pane = new JPanel();
		pane.setLayout(new BoxLayout(pane, BoxLayout.Y_AXIS));
		pane.setBorder(new EmptyBorder(TOP_PADDING, 10, 10, 10));

		gameVersionComboBox = new JComboBox<>();
		gameVersionComboBox.setPrototypeDisplayValue("26.4-snapshot-10");
		snapshotCheckBox = new JCheckBox("Show snapshots");
		snapshotCheckBox.setToolTipText("Also list pre-releases, release candidates and snapshots");
		snapshotCheckBox.addActionListener(e -> updateGameVersions());
		addRow(pane, new JLabel("Minecraft Version:"), gameVersionComboBox, snapshotCheckBox);

		loaderVersionComboBox = new JComboBox<>(new String[] {files.loaderVersion()});
		addRow(pane, new JLabel("Loader Version:"), loaderVersionComboBox);

		installLocation = new JTextField(Utils.findDefaultInstallDir().toString(), 20);
		installLocation.setCaretPosition(0); // show the start of the path, like the reference
		JButton selectFolder = new JButton("...");
		selectFolder.setPreferredSize(new Dimension(selectFolder.getPreferredSize().width, installLocation.getPreferredSize().height));
		selectFolder.addActionListener(e -> selectInstallLocation());
		addRow(pane, new JLabel("Select Install Location"), installLocation, selectFolder);

		createProfile = new JCheckBox("Create profile", true);
		addRow(pane, createProfile);

		statusLabel = new JLabel("Loading versions");
		addRow(pane, statusLabel);

		installButton = new JButton("Install");
		installButton.setEnabled(false);
		installButton.addActionListener(e -> onInstall());
		addRow(pane, installButton);
		pane.add(Box.createVerticalGlue());

		return pane;
	}

	private void addRow(JPanel parent, Component... components) {
		if (parent.getComponentCount() > 0) parent.add(Box.createVerticalStrut(ROW_GAP));

		JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));

		for (Component comp : components) row.add(comp);

		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		row.setAlignmentX(Component.CENTER_ALIGNMENT);
		parent.add(row);
	}

	void loadVersions() {
		new Thread(() -> {
			try {
				MinecraftVersions loaded = MinecraftVersions.load(Paths.get(installLocation.getText()));

				SwingUtilities.invokeLater(() -> {
					versions = loaded;
					updateGameVersions();
					setStatus(loaded.isOffline() ? "Offline: showing installed versions only" : "Ready to install", false);
					installButton.setEnabled(true);
				});
			} catch (Exception e) {
				SwingUtilities.invokeLater(() -> setStatus(e.getMessage(), true));
			}
		}, "Version list").start();
	}

	private void updateGameVersions() {
		if (versions == null) return;

		Object selected = gameVersionComboBox.getSelectedItem();
		gameVersionComboBox.removeAllItems();

		for (MinecraftVersions.Version v : versions.list(snapshotCheckBox.isSelected())) {
			gameVersionComboBox.addItem(v.id);
		}

		if (selected != null) gameVersionComboBox.setSelectedItem(selected);
		if (gameVersionComboBox.getSelectedIndex() < 0 && gameVersionComboBox.getItemCount() > 0) gameVersionComboBox.setSelectedIndex(0);

		Dimension pref = getPreferredSize();
		if (pref.width > getWidth() || pref.height > getHeight()) setSize(Math.max(getWidth(), pref.width), Math.max(getHeight(), pref.height));
	}

	private void selectInstallLocation() {
		JFileChooser chooser = new JFileChooser();
		chooser.setCurrentDirectory(new File(installLocation.getText()));
		chooser.setDialogTitle("Select Install Location");
		chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		chooser.setAcceptAllFileFilterUsed(false);

		if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			installLocation.setText(chooser.getSelectedFile().getAbsolutePath());
			installLocation.setCaretPosition(0);
		}
	}

	private void onInstall() {
		String gameVersion = (String) gameVersionComboBox.getSelectedItem();
		if (gameVersion == null) return;

		if (MojangLauncherHelperWrapper.isMojangLauncherOpen()) {
			int answer = JOptionPane.showConfirmDialog(this,
					"Please close the Minecraft Launcher before installing, so it does not overwrite the new profile.\n\nContinue anyway?",
					"Minecraft Launcher is open", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (answer != JOptionPane.YES_OPTION) return;
		}

		Path mcDir = Paths.get(installLocation.getText()).toAbsolutePath();
		Main.LauncherType launcherType = null;

		if (createProfile.isSelected()) {
			List<Main.LauncherType> types = Main.LauncherType.installed(mcDir);

			if (types.isEmpty()) {
				setStatus("No launcher profiles found. Run the Minecraft Launcher once, then install again.", true);
				return;
			}

			launcherType = types.size() == 1 ? types.get(0) : askLauncherType();
			if (launcherType == null) return;
		}

		final Main.LauncherType profileTarget = launcherType;
		installButton.setEnabled(false);
		setStatus("Installing Fiber " + files.loaderVersion() + " for Minecraft " + gameVersion, false);

		new Thread(() -> {
			try {
				String versionId = ClientInstall.install(mcDir, gameVersion, files, this);
				if (profileTarget != null) ClientInstall.createProfile(mcDir.resolve(profileTarget.profileFile), versionId, gameVersion);

				SwingUtilities.invokeLater(() -> {
					setStatus("Ready to install", false);
					showInstalledMessage(gameVersion, mcDir.resolve("mods"));
				});
			} catch (Throwable t) {
				t.printStackTrace();
				SwingUtilities.invokeLater(() -> showError(t));
			} finally {
				SwingUtilities.invokeLater(() -> installButton.setEnabled(true));
			}
		}, "Install").start();
	}

	private Main.LauncherType askLauncherType() {
		Main.LauncherType[] options = Main.LauncherType.values();
		String[] labels = new String[options.length];

		for (int i = 0; i < options.length; i++) labels[i] = options[i].displayName;

		int choice = JOptionPane.showOptionDialog(this,
				"Two Minecraft Launcher installations were found. Which one should get the Fiber profile?\n\n"
						+ "- Microsoft Store / Xbox: if you start Minecraft from the Xbox app or the Microsoft Store.\n"
						+ "- Standalone: if you downloaded the launcher from minecraft.net.",
				Main.TITLE, JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, labels, labels[1]);
		return choice < 0 ? null : options[choice];
	}

	private void showInstalledMessage(String gameVersion, Path modsDir) {
		String html = String.format(Locale.ENGLISH,
				"<html><body style=\"%s\">Fiber %s for Minecraft %s has been installed.<br>"
						+ "Select the <b>%s</b> profile in the Minecraft Launcher to play.<br><br>"
						+ "Many mods also need <a href=\"%s\">Fabric API</a> in your <a href=\"fiber://mods\">mods folder</a>.</body></html>",
				editorStyle(), files.loaderVersion(), gameVersion, ClientInstall.profileName(gameVersion), FABRIC_API_URL);
		JEditorPane pane = new JEditorPane("text/html", html);
		pane.setEditable(false);
		pane.setOpaque(false);
		pane.setCaret(new NoopCaret());
		pane.addHyperlinkListener(e -> {
			if (e.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;

			try {
				if ("fiber://mods".equals(e.getDescription())) {
					Desktop.getDesktop().open(modsDir.toFile());
				} else {
					Desktop.getDesktop().browse(new URI(e.getDescription()));
				}
			} catch (Exception ex) {
				showError(ex);
			}
		});

		ImageIcon icon = icons != null && !icons.isEmpty() ? new ImageIcon(icons.get(icons.size() - 1).getScaledInstance(64, 64, Image.SCALE_SMOOTH)) : null;
		JOptionPane.showMessageDialog(this, pane, "Successfully Installed", JOptionPane.INFORMATION_MESSAGE, icon);
	}

	private void showError(Throwable t) {
		String message = t.getMessage() != null ? t.getMessage() : t.toString();
		setStatus(message, true);
		JOptionPane.showMessageDialog(this, message, "Installation failed", JOptionPane.ERROR_MESSAGE);
	}

	private String editorStyle() {
		Font font = new JLabel().getFont();
		return String.format(Locale.ENGLISH, "font-family:%s;font-size:%dpt;", font.getFamily(), font.getSize());
	}

	private void setStatus(String text, boolean error) {
		statusLabel.setText(text);
		statusLabel.setForeground(error ? Color.RED : UIManager.getColor("Label.foreground"));
	}

	@Override
	public void updateProgress(String text) {
		SwingUtilities.invokeLater(() -> setStatus(text, false));
	}

	@Override
	public void error(Throwable throwable) {
		SwingUtilities.invokeLater(() -> showError(throwable));
	}

	private void applyIcons() {
		icons = new ArrayList<>();

		for (int size : new int[] {16, 32, 48, 64, 128, 256}) {
			try {
				icons.add(ImageIO.read(InstallerWindow.class.getClassLoader().getResource("fiber/icons/icon-" + size + ".png")));
			} catch (Exception e) {
				// a missing size only affects scaling quality
			}
		}

		if (icons.isEmpty()) return;

		setIconImages(icons);

		try { // java.awt.Taskbar is Java 9+; the installer targets Java 8
			Class<?> taskbarClass = Class.forName("java.awt.Taskbar");
			Method getTaskbar = taskbarClass.getDeclaredMethod("getTaskbar");
			Method setIconImage = taskbarClass.getDeclaredMethod("setIconImage", Image.class);
			setIconImage.invoke(getTaskbar.invoke(null), icons.get(icons.size() - 1));
		} catch (Exception e) {
			// unsupported platform or Java 8
		}
	}
}
