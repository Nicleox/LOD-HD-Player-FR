"""Play HD's new-version message, a stopped download and the start of the new version, in a real console window that stays hidden.

    python test_update_console.py <new folder>

The questions only appear in a real window, so the other updater tests can't reach them. This types keys into the window's
own input and reads its text. It uses the fixtures of render_updater.py and the server on this PC, and never the desktop.
"""
import ctypes
import json
import os
import subprocess
import sys
import time
from ctypes import wintypes
from pathlib import Path

HERE = Path(__file__).resolve().parent
kernel = ctypes.WinDLL('kernel32', use_last_error=True)
kernel.CreateFileW.restype = wintypes.HANDLE


class Key(ctypes.Structure):
    _fields_ = [('type', wintypes.WORD), ('pad', wintypes.WORD), ('down', wintypes.BOOL), ('repeat', wintypes.WORD), ('code', wintypes.WORD),
                ('scan', wintypes.WORD), ('letter', wintypes.WCHAR), ('state', wintypes.DWORD)]


class Info(ctypes.Structure):
    _fields_ = [('size', wintypes._COORD), ('cursor', wintypes._COORD), ('attributes', wintypes.WORD), ('window', wintypes.SMALL_RECT),
                ('maximum', wintypes._COORD)]


# Runs in a process of its own, because a process can only be attached to one console.
def attached(pid, keys):
    kernel.FreeConsole()
    if not kernel.AttachConsole(pid):
        return
    share = 3
    if keys:
        handle = wintypes.HANDLE(kernel.CreateFileW('CONIN$', 0xC0000000, share, None, 3, 0, None))
        for letter in keys:
            code = {'\r': 13, '\x1b': 27}.get(letter, ord(letter.upper()))
            for down in (1, 0):
                kernel.WriteConsoleInputW(handle, ctypes.byref(Key(1, 0, down, 1, code, 0, letter, 0)), 1, ctypes.byref(wintypes.DWORD()))
        return
    handle = wintypes.HANDLE(kernel.CreateFileW('CONOUT$', 0xC0000000, share, None, 3, 0, None))
    info = Info()
    kernel.GetConsoleScreenBufferInfo(handle, ctypes.byref(info))
    lines = []
    for row in range(info.cursor.Y + 1):
        text = ctypes.create_unicode_buffer(info.size.X + 1)
        kernel.ReadConsoleOutputCharacterW(handle, text, info.size.X, wintypes._COORD(0, row), ctypes.byref(wintypes.DWORD()))
        lines.append(text.value.rstrip())
    sys.stdout.reconfigure(encoding='utf-8')
    print('\n'.join(lines))


class Window:
    def __init__(self, command, env):
        start = subprocess.STARTUPINFO(dwFlags=subprocess.STARTF_USESHOWWINDOW, wShowWindow=0)
        self.child = subprocess.Popen(f'cmd /d /c "mode con cols=150 lines=200 & "{command}""', env=env, startupinfo=start,
                                      creationflags=subprocess.CREATE_NEW_CONSOLE)
        self.text = ''

    def call(self, keys=''):
        return subprocess.run([sys.executable, __file__, '--attached', str(self.child.pid), keys], capture_output=True).stdout.decode('utf-8')

    def wait(self, part, seconds=30):
        end = time.time() + seconds
        while time.time() < end:
            text = self.call()
            self.text = text if text.strip() else self.text
            if part in self.text:
                return
            time.sleep(0.2)
        raise SystemExit(f'Not shown in {seconds} s: {part!r}\n{self.text}')

    def close(self):
        # Only the processes this test started
        subprocess.run(['taskkill', '/t', '/f', '/pid', str(self.child.pid)], capture_output=True)


def main(scratch):
    scratch.mkdir(parents=True)
    served = scratch / 'served'
    served.mkdir()
    server = subprocess.Popen([sys.executable, '-B', HERE / 'update_server.py', served], stdout=subprocess.PIPE, text=True)
    window = None
    passed = 0

    def done(name):
        nonlocal passed
        passed += 1
        print(f'PASS {name}', flush=True)
    try:
        subprocess.run([sys.executable, '-B', HERE / 'render_updater.py', scratch, server.stdout.readline().strip()], check=True)
        java, retail, support = scratch / 'Java 25', scratch / 'retail/files', scratch / 'support'
        for path, text in ((java / 'release', 'JAVA_VERSION="25"\nOS_ARCH="amd64"\n'), (java / 'bin/java.exe', 'x'), (retail / 'version', '5'),
                           (support / 'gfx/intro.mp4', 'locally supplied intro')):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, newline='\n')
        env = {key: value for key, value in os.environ.items() if key != 'LOD_HD_UNATTENDED'}
        env['LOCALAPPDATA'] = str(scratch / 'AppData')
        command = ' '.join(f'"{part}"' for part in (scratch / 'site-14' / 'Setup.cmd', '-JavaHome', java, '-RetailFiles', retail, '-LocalSupport', support))
        setup = subprocess.run(f'cmd /d /s /c "{command}"', env=env, input=b'N\r\n', capture_output=True)
        assert not setup.returncode, setup
        root = scratch / 'AppData/LOD HD Player'
        control = root / '.hd-control'
        started = 'Fixture launcher is verification-only.'  # what the stand-in for the game says

        def installed():
            return json.loads((control / 'active.json').read_text(encoding='utf-8-sig'))['release']

        def play(serve):
            nonlocal window
            (served / 'mode.txt').write_text(serve)
            (control / 'update-check.json').unlink(missing_ok=True)
            window = Window(root / 'Play HD.cmd', env)

        (served / 'latest.txt').write_text('v0.1.15-beta')
        play('ok 1')
        window.wait('just press Enter to play')
        for part in ('Your version:  0.1.14-beta', 'New version:   0.1.15-beta', '- News of 15', 'turn this message off'):
            assert part in window.text, window.text
        window.call('\r')
        window.wait(started)
        window.close()
        record = json.loads((control / 'update-check.json').read_text(encoding='utf-8-sig'))
        assert record['declinedVersion'] == '0.1.15-beta' and installed().endswith('14-beta')
        done('Play HD shows the new version, and Enter plays')

        window = Window(root / 'Play HD.cmd', env)
        window.wait(started)
        assert 'new version' not in window.text, window.text
        window.close()
        done('the next start asks nothing')

        play('slow 2')
        window.wait('just press Enter to play')
        window.call('Y\r')
        window.wait('MB/s')
        window.call('\x1b')
        window.wait('type D')
        window.call('\r')
        window.wait(started)
        assert 'The download was stopped.' in window.text and 'unchanged and starts now' in window.text, window.text
        window.close()
        assert list((control / 'downloads').glob('*.partial')) and installed().endswith('14-beta')
        done('Y downloads with progress, Esc stops it, the part is kept, and the game starts')

        play('ok 3')
        window.wait('just press Enter to play')
        window.call('Y\r')
        window.wait('Press Enter to start the game')
        for part in ('Continuing the earlier download', 'LOD HD Player is now version 0.1.15-beta.'):
            assert part in window.text, window.text
        assert started not in window.text and installed().endswith('15-beta')
        window.call('\r')
        window.wait(started)
        window.close()
        assert not (control / 'downloads').exists()
        done('the next Y continues the download, updates, and Enter starts the new version')

        (served / 'latest.txt').write_text('v0.1.16-beta')
        (served / 'mode.txt').write_text('slow 4')
        window = Window(root / 'Update.cmd', env)
        window.wait('Update now? [Y/N]')
        window.call('Y\r')
        window.wait('MB/s')
        window.call('\x1b')
        window.wait('type D')
        window.call('D\r')
        window.wait('The unfinished download was deleted.')
        window.wait('The download was stopped.')
        window.close()
        assert not list(control.glob('downloads/*.partial')) and installed().endswith('15-beta')
        done('Update.cmd: a stopped download can be deleted')
    finally:
        if window:
            window.close()
        server.kill()
    print(f'UPDATE_CONSOLE={passed} passed, 0 failed, 0 skipped')


if __name__ == '__main__':
    if sys.argv[1] == '--attached':
        attached(int(sys.argv[2]), sys.argv[3])
    else:
        main(Path(sys.argv[1]).resolve())
