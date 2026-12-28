using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Text;
using System.IO;
using System.Media;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows.Forms;

[assembly: AssemblyTitle("Floating Task Timer")]
[assembly: AssemblyProduct("Floating Task Timer")]
[assembly: AssemblyVersion("2.0.0.0")]

/// Floating Task Timer for Windows. All drawing uses a 360x640 design grid, scaled to the screen DPI.
class TimerForm : Form
{
    enum State { Ready, Running, Paused, Done }

    const int FullW = 360, FullH = 640, MiniSize = 132;
    static readonly int[] Presets = { 5, 15, 25, 50 };

    State state = State.Ready;
    long totalMs, remainingMs;
    DateTime endAt, ringUntil;
    bool mini, onTop = true, loading = true;
    float k = 1f;
    Point dragFrom, windowFrom;
    bool dragging, moved;
    string hot = "";

    readonly TextBox task = new TextBox(), hours = new TextBox(), minutes = new TextBox();
    readonly Timer clock = new Timer();
    readonly Dictionary<string, RectangleF> buttons = new Dictionary<string, RectangleF>();
    SoundPlayer alarm;

    static readonly string Folder = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "FloatingTaskTimer");
    static readonly string SettingsFile = Path.Combine(Folder, "settings.txt");

    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] static extern bool FlashWindow(IntPtr handle, bool invert);

    static Color C(int rgb) { return Color.FromArgb(255, Color.FromArgb(rgb)); }

    TimerForm()
    {
        Text = "Floating Task Timer";
        FormBorderStyle = FormBorderStyle.None;
        AutoScaleMode = AutoScaleMode.None;
        BackColor = C(0x0D0F16);
        DoubleBuffered = true;
        KeyPreview = true;
        StartPosition = FormStartPosition.Manual;
        Location = new Point(100, 100);
        try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch (Exception) { }
        using (Graphics g = CreateGraphics()) k = g.DpiX / 96f;
        // Shrink on short screens so the whole window always fits.
        k = Math.Min(k, (Screen.PrimaryScreen.WorkingArea.Height - 16) / (float)FullH);

        SetupBox(task, 14f, 80);
        SetupBox(hours, 13f, 3);
        SetupBox(minutes, 13f, 3);
        task.Text = "Focus task";
        hours.Text = "0";
        minutes.Text = "25";
        LoadSettings();
        loading = false;

        task.TextChanged += delegate { Invalidate(); };
        EventHandler changed = delegate
        {
            if (loading) return;
            if (state == State.Done) Reset();
            Invalidate();
        };
        hours.TextChanged += changed;
        minutes.TextChanged += changed;

        alarm = MakeAlarm();
        clock.Interval = 100;
        clock.Tick += delegate { Tick(); };
        clock.Start();
        ApplyMode();
        TopMost = onTop;
        Shown += delegate { task.Select(0, 0); ActiveControl = null; }; // don't open with the task name selected
    }

    protected override CreateParams CreateParams
    {
        get
        {
            CreateParams p = base.CreateParams;
            p.Style |= 0x20000;       // WS_MINIMIZEBOX: taskbar click minimises a borderless window
            p.ClassStyle |= 0x20000;  // drop shadow
            return p;
        }
    }

    void SetupBox(TextBox box, float size, int max)
    {
        box.BorderStyle = BorderStyle.None;
        box.BackColor = C(0x1C1F2E);
        box.ForeColor = Color.White;
        box.TextAlign = HorizontalAlignment.Center;
        box.MaxLength = max;
        box.Font = new Font("Segoe UI", size * k * 96f / DeviceDpiX(), FontStyle.Regular);
        Controls.Add(box);
    }

    float DeviceDpiX() { using (Graphics g = CreateGraphics()) return g.DpiX; }

    // ---------- behaviour (same rules as the original timer) ----------

    static int Number(TextBox b)
    {
        int v;
        return int.TryParse(b.Text.Trim(), out v) && v > 0 ? v : 0;
    }

    long DurationMs() { return (Number(hours) * 3600L + Number(minutes) * 60L) * 1000L; }

    long TimeLeft()
    {
        if (state == State.Running) return Math.Max(0, (long)(endAt - DateTime.UtcNow).TotalMilliseconds);
        if (state == State.Paused) return remainingMs;
        return state == State.Done ? 0 : DurationMs();
    }

    void Toggle()
    {
        if (state == State.Running)
        {
            remainingMs = TimeLeft();
            state = State.Paused;
        }
        else
        {
            long left = state == State.Paused ? remainingMs : DurationMs();
            if (left <= 0)
            {
                MessageBox.Show(this, "Enter a duration greater than zero.", Text);
                return;
            }
            StopAlarm();
            if (state != State.Paused) totalMs = left;
            endAt = DateTime.UtcNow.AddMilliseconds(left);
            state = State.Running;
        }
        Refreshed();
    }

    void Reset()
    {
        StopAlarm();
        state = State.Ready;
        Refreshed();
    }

    void Finish()
    {
        state = State.Done;
        if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
        TopMost = true;
        Activate();
        try { FlashWindow(Handle, true); } catch (Exception) { }
        ringUntil = DateTime.UtcNow.AddSeconds(60);
        try { alarm.PlayLooping(); } catch (Exception) { SystemSounds.Exclamation.Play(); }
        Refreshed();
    }

    void StopAlarm()
    {
        if (ringUntil == DateTime.MinValue) return;
        ringUntil = DateTime.MinValue;
        try { alarm.Stop(); } catch (Exception) { }
        TopMost = onTop;
    }

    void Refreshed()
    {
        bool editable = state == State.Ready || state == State.Done;
        hours.Enabled = minutes.Enabled = editable;
        Invalidate();
    }

    int shownSecond = -1;
    void Tick()
    {
        if (state == State.Running && TimeLeft() <= 0) Finish();
        if (ringUntil != DateTime.MinValue && DateTime.UtcNow > ringUntil) StopAlarm();
        int second = (int)((TimeLeft() + 999) / 1000);
        string name = task.Text.Trim().Length > 0 ? task.Text.Trim() : "Floating Task Timer";
        string title = Format(TimeLeft()) + " - " + name;
        if (Text != title) Text = title;
        if (second != shownSecond || state == State.Done)
        {
            shownSecond = second;
            Invalidate();
        }
    }

    static string Format(long ms)
    {
        long s = (ms + 999) / 1000, h = s / 3600, m = s % 3600 / 60;
        return h > 0 ? string.Format("{0:00}:{1:00}:{2:00}", h, m, s % 60) : string.Format("{0:00}:{1:00}", m, s % 60);
    }

    /// Three soft beeps and a pause, generated in memory so no sound file is needed.
    static SoundPlayer MakeAlarm()
    {
        const int rate = 22050, samples = rate * 3 / 2;
        MemoryStream s = new MemoryStream();
        BinaryWriter w = new BinaryWriter(s);
        w.Write("RIFF".ToCharArray()); w.Write(36 + samples * 2); w.Write("WAVEfmt ".ToCharArray());
        w.Write(16); w.Write((short)1); w.Write((short)1); w.Write(rate); w.Write(rate * 2);
        w.Write((short)2); w.Write((short)16); w.Write("data".ToCharArray()); w.Write(samples * 2);
        for (int i = 0; i < samples; i++)
        {
            double t = i / (double)rate, inBeep = t % 0.25;
            double level = t < 0.75 && inBeep < 0.16 ? Math.Sin(Math.PI * inBeep / 0.16) : 0;
            w.Write((short)(level * 11000 * Math.Sin(2 * Math.PI * 880 * t)));
        }
        s.Position = 0;
        return new SoundPlayer(s);
    }

    // ---------- window modes ----------

    Rectangle Box(float x, float y, float w, float h)
    {
        return new Rectangle((int)(x * k), (int)(y * k), (int)(w * k), (int)(h * k));
    }

    void ApplyMode()
    {
        int w = (int)((mini ? MiniSize : FullW) * k), h = (int)((mini ? MiniSize : FullH) * k);
        ClientSize = new Size(w, h);
        using (GraphicsPath p = mini ? Circle(new RectangleF(0, 0, w, h)) : Rounded(new RectangleF(0, 0, w, h), 18 * k))
            Region = new Region(p);
        task.Visible = hours.Visible = minutes.Visible = !mini;
        Place(task, 36, 56, 288, 44);
        Place(hours, 102, 468, 48, 36);
        Place(minutes, 208, 468, 48, 36);
        KeepOnScreen();
        Refreshed();
    }

    /// Centre a single-line text box inside its rounded background.
    void Place(TextBox b, float x, float y, float w, float h)
    {
        Rectangle r = Box(x, y, w, h);
        b.SetBounds(r.X, r.Y + (r.Height - b.PreferredHeight) / 2, r.Width, b.PreferredHeight);
    }

    void KeepOnScreen()
    {
        Rectangle a = Screen.FromPoint(Location).WorkingArea;
        Location = new Point(Math.Max(a.Left, Math.Min(Location.X, a.Right - Width)),
                             Math.Max(a.Top, Math.Min(Top, a.Bottom - Height)));
    }

    // ---------- drawing ----------

    static GraphicsPath Rounded(RectangleF r, float radius)
    {
        float d = radius * 2;
        GraphicsPath p = new GraphicsPath();
        p.AddArc(r.X, r.Y, d, d, 180, 90);
        p.AddArc(r.Right - d, r.Y, d, d, 270, 90);
        p.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
        p.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
        p.CloseFigure();
        return p;
    }

    static GraphicsPath Circle(RectangleF r)
    {
        GraphicsPath p = new GraphicsPath();
        p.AddEllipse(r);
        return p;
    }

    static void Label(Graphics g, string s, float size, FontStyle style, Color color, RectangleF r, string family = "Segoe UI")
    {
        using (Font f = new Font(family, size, style, GraphicsUnit.Pixel))
        using (SolidBrush b = new SolidBrush(color))
        using (StringFormat sf = new StringFormat())
        {
            sf.Alignment = sf.LineAlignment = StringAlignment.Center;
            sf.FormatFlags = StringFormatFlags.NoWrap;
            g.DrawString(s, f, b, r, sf);
        }
    }

    void Pill(Graphics g, string id, RectangleF r, Color from, Color to, string text, float size, bool enabled = true)
    {
        if (hot == id && enabled)
        {
            from = ControlPaint.Light(from, 0.25f);
            to = ControlPaint.Light(to, 0.25f);
        }
        using (GraphicsPath p = Rounded(r, r.Height / 2))
        using (LinearGradientBrush b = new LinearGradientBrush(r, from, to, 0f))
            g.FillPath(b, p);
        Label(g, text, size, FontStyle.Bold, enabled ? Color.White : C(0x6B7288), r);
        if (enabled) buttons[id] = r;
    }

    void Ring(Graphics g, float cx, float cy, float r, float stroke, bool glow)
    {
        Color from = state == State.Paused ? C(0xFFB547) : state == State.Done ? C(0x34D399) : C(0x8B7CFF);
        Color to = state == State.Paused ? C(0xFF7A59) : state == State.Done ? C(0x22D3EE) : C(0x38E1FF);
        long total = state == State.Ready ? DurationMs() : totalMs;
        float progress = state == State.Done ? 1f : total <= 0 ? 0 : 1f - TimeLeft() / (float)total;
        float sweep = 360 * Math.Max(0, Math.Min(1, progress));
        RectangleF box = new RectangleF(cx - r, cy - r, r * 2, r * 2);
        using (Pen track = new Pen(C(0x222636), stroke)) g.DrawEllipse(track, box);
        if (sweep <= 0) return;
        using (LinearGradientBrush b = new LinearGradientBrush(
            new RectangleF(box.X - stroke * 2, box.Y - stroke * 2, box.Width + stroke * 4, box.Height + stroke * 4), from, to, 60f))
        {
            if (glow)
            {
                float pulse = state == State.Done
                    ? 1f + 0.8f * (float)Math.Abs(Math.Sin(DateTime.UtcNow.TimeOfDay.TotalMilliseconds / 350)) : 1f;
                for (int i = 3; i >= 1; i--)
                    using (Pen halo = new Pen(Color.FromArgb(22, from), stroke * (1 + i * 0.7f * pulse)))
                    {
                        halo.StartCap = halo.EndCap = LineCap.Round;
                        g.DrawArc(halo, box, -90, sweep);
                    }
            }
            using (Pen pen = new Pen(b, stroke))
            {
                pen.StartCap = pen.EndCap = LineCap.Round;
                g.DrawArc(pen, box, -90, sweep);
            }
        }
        if (glow)
        {
            double a = sweep * Math.PI / 180;
            float d = stroke * 1.25f;
            g.FillEllipse(Brushes.White, cx + (float)Math.Sin(a) * r - d / 2, cy - (float)Math.Cos(a) * r - d / 2, d, d);
        }
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        Graphics g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        g.ScaleTransform(k, k);
        buttons.Clear();
        string time = Format(TimeLeft());

        if (mini)
        {
            float c = MiniSize / 2f;
            Ring(g, c, c, c - 9, 8, false);
            Label(g, state == State.Done ? "DONE" : time, time.Length > 5 ? 23 : 31, FontStyle.Bold, Color.White,
                  new RectangleF(0, 0, MiniSize, MiniSize));
            return;
        }

        using (LinearGradientBrush bg = new LinearGradientBrush(new RectangleF(0, 0, FullW, 260), C(0x1B1D30), C(0x0D0F16), 90f))
            g.FillRectangle(bg, 0, 0, FullW, 259);
        Label(g, "TASK TIMER", 12, FontStyle.Bold, C(0x8F97B0), new RectangleF(0, 14, FullW, 24));
        TitleButton(g, "mini", new RectangleF(12, 10, 32, 30), "\u25CE");
        TitleButton(g, "min", new RectangleF(280, 10, 32, 30), "\u2013");
        TitleButton(g, "close", new RectangleF(316, 10, 32, 30), "\u2715");

        Field(g, new RectangleF(24, 56, 312, 44));

        float cx = FullW / 2f, cy = 246;
        using (SolidBrush dot = new SolidBrush(Color.FromArgb(51, Color.White)))
            for (int i = 0; i < 60; i++)
            {
                double a = Math.PI * 2 * i / 60;
                float d = i % 5 == 0 ? 3.4f : 1.8f;
                g.FillEllipse(dot, cx + (float)Math.Sin(a) * 101 - d / 2, cy - (float)Math.Cos(a) * 101 - d / 2, d, d);
            }
        Ring(g, cx, cy, 118, 12, true);
        Label(g, time, time.Length > 5 ? 42 : 60, FontStyle.Regular, Color.White,
              new RectangleF(cx - 110, cy - 45, 220, 80), "Segoe UI Light");
        string caption = state == State.Running ? "RUNNING" : state == State.Paused ? "PAUSED"
                       : state == State.Done ? "TIME IS UP" : "READY";
        Color accent = state == State.Paused ? C(0xFFB547) : state == State.Done ? C(0x34D399) : C(0x8B7CFF);
        Label(g, caption, 12, FontStyle.Bold, accent, new RectangleF(cx - 100, cy + 40, 200, 22));

        bool editable = state == State.Ready || state == State.Done;
        for (int i = 0; i < Presets.Length; i++)
        {
            bool on = Number(hours) == 0 && Number(minutes) == Presets[i];
            Color fill = on ? C(0x4B448F) : C(0x1C1F2E);
            Pill(g, "p" + Presets[i], new RectangleF(24 + i * 80, 414, 72, 38), fill, fill, Presets[i] + " min", 13, editable);
        }
        Field(g, new RectangleF(98, 468, 56, 36));
        Field(g, new RectangleF(204, 468, 56, 36));
        Label(g, "h", 14, FontStyle.Regular, C(0x9CA4B3), new RectangleF(154, 468, 24, 36));
        Label(g, "m", 14, FontStyle.Regular, C(0x9CA4B3), new RectangleF(260, 468, 24, 36));

        Pill(g, "reset", new RectangleF(24, 522, 100, 52), C(0x1C1F2E), C(0x1C1F2E), state == State.Done ? "Dismiss" : "Reset", 15);
        bool running = state == State.Running;
        Pill(g, "start", new RectangleF(136, 522, 200, 52), running ? C(0x343A52) : C(0x7C6CFF), running ? C(0x2A2F44) : C(0x3BB8F0),
             running ? "Pause" : state == State.Paused ? "Resume" : state == State.Done ? "Start again" : "Start", 17);

        RectangleF sw = new RectangleF(284, 594, 46, 24);
        Label(g, "Always on top", 14, FontStyle.Regular, C(0xB8BFCC), new RectangleF(24, 594, 120, 24));
        using (GraphicsPath p = Rounded(sw, 12))
        using (SolidBrush b = new SolidBrush(onTop ? C(0x7C6CFF) : C(0x343A52)))
            g.FillPath(b, p);
        g.FillEllipse(Brushes.White, onTop ? sw.Right - 21 : sw.Left + 3, sw.Top + 3, 18, 18);
        buttons["top"] = new RectangleF(24, 590, 312, 32);
    }

    static void Field(Graphics g, RectangleF r)
    {
        using (GraphicsPath p = Rounded(r, 14))
        using (SolidBrush b = new SolidBrush(C(0x1C1F2E)))
        using (Pen pen = new Pen(C(0x2E3347)))
        {
            g.FillPath(b, p);
            g.DrawPath(pen, p);
        }
    }

    void TitleButton(Graphics g, string id, RectangleF r, string symbol)
    {
        if (hot == id)
            using (GraphicsPath p = Rounded(r, 8))
            using (SolidBrush b = new SolidBrush(id == "close" ? C(0xC0394B) : C(0x323642)))
                g.FillPath(b, p);
        Label(g, symbol, 15, FontStyle.Regular, C(0xDFE4F0), r);
        buttons[id] = r;
    }

    // ---------- mouse and keyboard ----------

    string HitTest(Point p)
    {
        foreach (KeyValuePair<string, RectangleF> b in buttons)
            if (b.Value.Contains(p.X / k, p.Y / k)) return b.Key;
        return "";
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        ActiveControl = null;
        if (e.Button != MouseButtons.Left) return;
        dragging = HitTest(e.Location) == "";
        moved = false;
        dragFrom = Cursor.Position;
        windowFrom = Location;
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        if (dragging && e.Button == MouseButtons.Left)
        {
            int dx = Cursor.Position.X - dragFrom.X, dy = Cursor.Position.Y - dragFrom.Y;
            if (Math.Abs(dx) + Math.Abs(dy) > 4) moved = true;
            if (moved) Location = new Point(windowFrom.X + dx, windowFrom.Y + dy);
            return;
        }
        string now = HitTest(e.Location);
        Cursor = now == "" ? Cursors.Default : Cursors.Hand;
        if (now != hot) { hot = now; Invalidate(); }
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        hot = "";
        Invalidate();
    }

    protected override void OnMouseUp(MouseEventArgs e)
    {
        bool wasDrag = dragging && moved;
        dragging = false;
        if (mini)
        {
            if (wasDrag) return;
            if (e.Button == MouseButtons.Right) { mini = false; ApplyMode(); }
            else if (e.Button == MouseButtons.Left) { if (state == State.Done) Reset(); else Toggle(); }
            return;
        }
        if (wasDrag || e.Button != MouseButtons.Left) return;
        string id = HitTest(e.Location);
        if (id == "close") Close();
        else if (id == "min") WindowState = FormWindowState.Minimized;
        else if (id == "mini") { mini = true; hot = ""; ApplyMode(); }
        else if (id == "start") Toggle();
        else if (id == "reset") Reset();
        else if (id == "top") { onTop = !onTop; TopMost = onTop; Invalidate(); }
        else if (id.StartsWith("p"))
        {
            hours.Text = "0";
            minutes.Text = id.Substring(1);
            Invalidate();
        }
    }

    protected override bool ProcessCmdKey(ref Message msg, Keys key)
    {
        bool typing = ActiveControl is TextBox;
        if (key == Keys.Escape) { Reset(); return true; }
        if (key == Keys.Space && !typing) { Toggle(); return true; }
        if (key == Keys.Enter && typing) { ActiveControl = null; return true; }
        if (key == Keys.M && !typing) { mini = !mini; ApplyMode(); return true; }
        return base.ProcessCmdKey(ref msg, key);
    }

    // ---------- settings ----------

    void LoadSettings()
    {
        try
        {
            int x = Location.X, y = Location.Y;
            foreach (string line in File.ReadAllLines(SettingsFile))
            {
                int cut = line.IndexOf('=');
                if (cut < 0) continue;
                string name = line.Substring(0, cut), value = line.Substring(cut + 1);
                if (name == "task") task.Text = value;
                else if (name == "hours") hours.Text = value;
                else if (name == "minutes") minutes.Text = value;
                else if (name == "topmost") onTop = value == "True";
                else if (name == "mini") mini = value == "True";
                else if (name == "x") int.TryParse(value, out x);
                else if (name == "y") int.TryParse(value, out y);
            }
            Location = new Point(x, y);
        }
        catch (IOException) { }
        catch (UnauthorizedAccessException) { }
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        StopAlarm();
        try
        {
            Directory.CreateDirectory(Folder);
            Point at = WindowState == FormWindowState.Normal ? Location : RestoreBounds.Location;
            File.WriteAllLines(SettingsFile, new string[] {
                "task=" + task.Text, "hours=" + hours.Text, "minutes=" + minutes.Text,
                "topmost=" + onTop, "mini=" + mini, "x=" + at.X, "y=" + at.Y });
        }
        catch (IOException) { }
        catch (UnauthorizedAccessException) { }
        base.OnFormClosing(e);
    }

    [STAThread]
    static void Main()
    {
        try { SetProcessDPIAware(); } catch (Exception) { }
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        Application.Run(new TimerForm());
    }
}
