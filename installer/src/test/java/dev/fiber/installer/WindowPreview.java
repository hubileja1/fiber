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

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Development helper: lays out the installer window off-screen, waits for the
 * version list and paints the window contents into a PNG. Nothing on the
 * user's screen is captured.
 */
public final class WindowPreview {
	public static void main(String[] args) throws Exception {
		UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		EmbeddedFiles files = EmbeddedFiles.load();
		InstallerWindow[] holder = new InstallerWindow[1];

		SwingUtilities.invokeAndWait(() -> {
			InstallerWindow w = new InstallerWindow(files);
			w.pack();
			w.loadVersions();
			holder[0] = w;
		});

		InstallerWindow w = holder[0];

		for (int i = 0; i < 100 && "Loading versions".equals(findStatus(w)); i++) Thread.sleep(100);

		Thread.sleep(300);
		BufferedImage[] image = new BufferedImage[1];

		SwingUtilities.invokeAndWait(() -> {
			// Content area of the reference window (463x324 incl. a ~31 px title bar and ~8 px borders).
			int width = Math.max(InstallerWindow.WINDOW_WIDTH - 16, w.getContentPane().getPreferredSize().width);
			int height = Math.max(InstallerWindow.WINDOW_HEIGHT - 39, w.getContentPane().getPreferredSize().height);
			w.getContentPane().setSize(width, height);
			layoutAll(w.getContentPane());
			BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			w.getContentPane().printAll(g);
			g.dispose();
			image[0] = img;
			System.out.println("window title: " + w.getTitle() + ", content " + width + "x" + height
					+ ", versions listed: " + ((JComboBox<?>) find(w.getContentPane(), JComboBox.class)).getItemCount());
			w.dispose();
		});

		File out = new File(args[0]);
		out.getParentFile().mkdirs();
		ImageIO.write(image[0], "png", out);
		System.out.println("preview written to " + out);
		System.exit(0);
	}

	private static void layoutAll(java.awt.Container c) {
		c.doLayout();

		for (java.awt.Component child : c.getComponents()) {
			if (child instanceof java.awt.Container) layoutAll((java.awt.Container) child);
		}
	}

	private static String findStatus(InstallerWindow w) {
		java.awt.Component[] labels = w.getContentPane().getComponents();

		for (java.awt.Component row : labels) {
			if (row instanceof java.awt.Container) {
				for (java.awt.Component c : ((java.awt.Container) row).getComponents()) {
					if (c instanceof JLabel && ((JLabel) c).getText().startsWith("Loading")) return ((JLabel) c).getText();
				}
			}
		}

		return "";
	}

	private static java.awt.Component find(java.awt.Container root, Class<?> type) {
		for (java.awt.Component c : root.getComponents()) {
			if (type.isInstance(c)) return c;

			if (c instanceof java.awt.Container) {
				java.awt.Component found = find((java.awt.Container) c, type);
				if (found != null) return found;
			}
		}

		return null;
	}
}
