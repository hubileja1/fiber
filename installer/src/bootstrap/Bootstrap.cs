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

// Windows launcher for the Fiber Installer.
//
// The installer .exe is this small program with the installer .jar appended to it.
// Java reads the jar from the end of the file, so the .exe itself is started with
// "javaw -jar <this .exe>". The launcher's only job is to find a Java runtime: most
// players have no separate Java installation, but the Minecraft Launcher (and Prism
// Launcher) keep their own runtimes, which are searched as well.
//
// Built with the C# compiler that ships with .NET Framework 4 (part of Windows 10/11).
// Troubleshooting: set FIBER_BOOTSTRAP_LOG=1 to write %TEMP%\fiber-installer-bootstrap.log.
// FIBER_BOOTSTRAP_SOURCES=javahome,registry,path,minecraft,prism,common limits the search.

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Windows.Forms;
using Microsoft.Win32;

internal static class Bootstrap
{
    private const string DownloadUrl = "https://adoptium.net/temurin/releases/";
    private const string MinecraftLauncherPackage = "Microsoft.4297127D64EC6_8wekyb3d8bbwe";

    private static readonly StringBuilder Log = new StringBuilder();

    [STAThread]
    private static int Main(string[] args)
    {
        string self = Process.GetCurrentProcess().MainModule.FileName;
        string java = null;

        try
        {
            java = FindJava();
        }
        catch (Exception e)
        {
            Log.AppendLine("Java search failed: " + e);
        }

        WriteLog();

        if (java == null)
        {
            DialogResult answer = MessageBox.Show(
                "Fiber Installer needs Java 8 or newer, but no Java installation was found.\n\n" +
                "If you use the Minecraft Launcher, start Minecraft once and run the installer again.\n" +
                "Otherwise install Java (Eclipse Temurin) and run the installer again.\n\n" +
                "Open the Java download page now?",
                "Fiber Installer", MessageBoxButtons.YesNo, MessageBoxIcon.Error);

            if (answer == DialogResult.Yes) Process.Start(DownloadUrl);
            return 1;
        }

        var arguments = new StringBuilder();
        arguments.Append("-jar ").Append(Quote(self));
        foreach (string arg in args) arguments.Append(' ').Append(Quote(arg));

        try
        {
            var psi = new ProcessStartInfo(java, arguments.ToString())
            {
                UseShellExecute = false,
                WorkingDirectory = Path.GetDirectoryName(self)
            };
            Process.Start(psi);
            return 0;
        }
        catch (Exception e)
        {
            MessageBox.Show("Could not start Java (" + java + "):\n" + e.Message, "Fiber Installer",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }

    /// <summary>Returns the path of a javaw.exe, or null.</summary>
    internal static string FindJava()
    {
        foreach (string home in CandidateHomes())
        {
            if (string.IsNullOrEmpty(home)) continue;

            string javaw;
            try
            {
                javaw = Path.Combine(home.Trim().Trim('"'), "bin", "javaw.exe");
            }
            catch (ArgumentException)
            {
                continue; // invalid characters in a registry or PATH entry
            }

            bool found = File.Exists(javaw);
            Log.AppendLine((found ? "FOUND  " : "absent ") + javaw);
            if (found) return javaw;
        }

        return null;
    }

    private static IEnumerable<string> CandidateHomes()
    {
        // 1. Explicit choice of the user
        if (Enabled("javahome")) yield return Environment.GetEnvironmentVariable("JAVA_HOME");

        // 2. Installed Java distributions (registry, 64- and 32-bit views)
        if (Enabled("registry"))
        {
            foreach (string home in RegistryHomes()) yield return home;
        }

        // 3. PATH (entries point at ...\bin)
        string path = Enabled("path") ? Environment.GetEnvironmentVariable("PATH") ?? "" : "";
        foreach (string dir in path.Split(';'))
        {
            if (dir.Trim().Length == 0) continue;
            string parent;
            try
            {
                parent = Path.GetDirectoryName(dir.Trim().Trim('"').TrimEnd('\\'));
            }
            catch (ArgumentException)
            {
                continue;
            }
            yield return parent;
        }

        // 4. Runtimes of the Minecraft Launcher: <base>\java-runtime-*\windows-*\java-runtime-*
        string localAppData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
        string programFilesX86 = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86);
        string programFiles = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);

        var launcherRuntimeRoots = new[]
        {
            Path.Combine(localAppData, "Packages", MinecraftLauncherPackage, "LocalCache", "Local", "runtime"),
            Path.Combine(programFilesX86, "Minecraft Launcher", "runtime"),
            Path.Combine(programFiles, "Minecraft Launcher", "runtime"),
            Path.Combine(appData, ".minecraft", "runtime")
        };

        if (Enabled("minecraft"))
        {
            foreach (string root in launcherRuntimeRoots)
            {
                foreach (string home in JavaHomesBelow(root, 3)) yield return home;
            }
        }

        // 5. Runtimes downloaded by Prism Launcher
        if (Enabled("prism"))
        {
            foreach (string home in JavaHomesBelow(Path.Combine(appData, "PrismLauncher", "java"), 3)) yield return home;
        }

        // 6. Usual installation folders
        if (Enabled("common"))
        {
            foreach (string vendor in new[] { "Java", "Eclipse Adoptium", "Microsoft", "Zulu", "BellSoft", "Amazon Corretto", "Semeru" })
            {
                foreach (string home in JavaHomesBelow(Path.Combine(programFiles, vendor), 2)) yield return home;
            }
        }
    }

    private static bool Enabled(string source)
    {
        string only = Environment.GetEnvironmentVariable("FIBER_BOOTSTRAP_SOURCES");
        if (string.IsNullOrEmpty(only)) return true;
        return only.Split(',').Any(s => s.Trim().Equals(source, StringComparison.OrdinalIgnoreCase));
    }

    private static IEnumerable<string> RegistryHomes()
    {
        var keys = new[]
        {
            // key, value name relative to each version subkey
            new[] { @"SOFTWARE\JavaSoft\JDK", "JavaHome" },
            new[] { @"SOFTWARE\JavaSoft\JRE", "JavaHome" },
            new[] { @"SOFTWARE\JavaSoft\Java Development Kit", "JavaHome" },
            new[] { @"SOFTWARE\JavaSoft\Java Runtime Environment", "JavaHome" },
            new[] { @"SOFTWARE\Eclipse Adoptium\JDK", @"hotspot\MSI|Path" },
            new[] { @"SOFTWARE\Eclipse Adoptium\JRE", @"hotspot\MSI|Path" },
            new[] { @"SOFTWARE\Microsoft\JDK", @"hotspot\MSI|Path" },
            new[] { @"SOFTWARE\Azul Systems\Zulu", "InstallationPath" }
        };
        var result = new List<string>();

        foreach (RegistryView view in new[] { RegistryView.Registry64, RegistryView.Registry32 })
        {
            foreach (string[] entry in keys)
            {
                try
                {
                    using (RegistryKey hklm = RegistryKey.OpenBaseKey(RegistryHive.LocalMachine, view))
                    using (RegistryKey root = hklm.OpenSubKey(entry[0]))
                    {
                        if (root == null) continue;

                        // Newest versions first (simple descending sort of the version names).
                        foreach (string version in root.GetSubKeyNames().OrderByDescending(VersionSortKey))
                        {
                            string subPath = version;
                            string valueName = entry[1];
                            int bar = valueName.IndexOf('|');
                            if (bar >= 0)
                            {
                                subPath = version + "\\" + valueName.Substring(0, bar);
                                valueName = valueName.Substring(bar + 1);
                            }

                            using (RegistryKey k = root.OpenSubKey(subPath))
                            {
                                if (k == null) continue;
                                var home = k.GetValue(valueName) as string;
                                if (!string.IsNullOrEmpty(home)) result.Add(home);
                            }
                        }
                    }
                }
                catch (Exception e)
                {
                    Log.AppendLine("registry " + entry[0] + ": " + e.Message);
                }
            }
        }

        return result;
    }

    private static string VersionSortKey(string version)
    {
        // Pads numeric parts so that "21.0.2" sorts after "8.0.392".
        return string.Join(".", version.Split('.', '_', '-', '+').Select(p => p.PadLeft(8, '0')).ToArray());
    }

    /// <summary>Directories up to <paramref name="depth"/> levels below root that contain bin\javaw.exe, newest first.</summary>
    private static IEnumerable<string> JavaHomesBelow(string root, int depth)
    {
        var found = new List<string>();
        Collect(root, depth, found);
        return found;
    }

    private static void Collect(string dir, int depth, List<string> found)
    {
        try
        {
            if (!Directory.Exists(dir)) return;

            if (File.Exists(Path.Combine(dir, "bin", "javaw.exe")))
            {
                found.Add(dir);
                return;
            }

            if (depth <= 0) return;

            foreach (string child in Directory.GetDirectories(dir).OrderByDescending(d => d, StringComparer.OrdinalIgnoreCase))
            {
                Collect(child, depth - 1, found);
            }
        }
        catch (Exception e)
        {
            Log.AppendLine("cannot list " + dir + ": " + e.Message);
        }
    }

    private static string Quote(string arg)
    {
        if (arg.Length > 0 && arg.IndexOfAny(new[] { ' ', '\t', '"' }) < 0) return arg;
        // Windows command line quoting: escape quotes and the backslashes before them.
        var sb = new StringBuilder("\"");
        int backslashes = 0;
        foreach (char c in arg)
        {
            if (c == '\\')
            {
                backslashes++;
                continue;
            }
            if (c == '"') sb.Append('\\', backslashes * 2 + 1);
            else sb.Append('\\', backslashes);
            backslashes = 0;
            sb.Append(c);
        }
        sb.Append('\\', backslashes * 2).Append('"');
        return sb.ToString();
    }

    private static void WriteLog()
    {
        if (Environment.GetEnvironmentVariable("FIBER_BOOTSTRAP_LOG") != "1") return;

        try
        {
            File.WriteAllText(Path.Combine(Path.GetTempPath(), "fiber-installer-bootstrap.log"), Log.ToString());
        }
        catch (IOException)
        {
            // logging is best effort
        }
    }
}
