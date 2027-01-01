"""Require actual MangoHud frame progress before attaching JFR."""
import math
import time


def progress(path):
    # Ignore incomplete writes. Only a full new row with advancing elapsed
    # time qualifies. The first two lines describe the machine.
    with path.open('rb') as stream:
        stream.readline()
        stream.readline()
        header = stream.readline().strip().split(b',')
        if not header or header[:2] != [b'fps', b'frametime'] or header[-1] != b'elapsed':
            return None
        stream.seek(0, 2)
        end = stream.tell()
        stream.seek(max(0, end - 4096))
        lines = stream.read().split(b'\n')
        if len(lines) < 2:
            return None
        row = lines[-2].strip().split(b',')
        if len(row) != len(header):
            return None
        try:
            fps, ms, elapsed = float(row[0]), float(row[1]), int(row[-1])
        except ValueError:
            return None
        if elapsed <= 0 or not all(math.isfinite(x) and x > 0 for x in (fps, ms)):
            return None
        return end - len(lines[-1]), elapsed


def playable(root, proc, start):
    # The disposable client consumes one request on its render thread. Never
    # reuse a previous arm's answer or trust a historical "world" log line.
    request, ok, blocked = (root/name for name in ('.play-request','.play-ok','.play-blocked'))
    if any(p.exists() or p.is_symlink() for p in (request,ok,blocked)):
        raise RuntimeError('Stale WorldProbe files')
    request.touch(exist_ok=False)
    deadline = time.monotonic()+3
    while time.monotonic()<deadline:
        if proc.poll() is not None or blocked.exists():
            raise RuntimeError('WorldProbe rejected gameplay')
        if ok.is_file() and not ok.is_symlink():
            return start()
        time.sleep(.01)
    raise TimeoutError('No fresh WorldProbe answer. JFR withheld.')


def start_recording(folder, proc, start, timeout=12):
    deadline = time.monotonic() + timeout
    first = None
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise RuntimeError('Client exited before frame logging')
        files = list(folder.glob('*.csv'))
        if len(files) > 1:
            raise RuntimeError('Ambiguous MangoHud logs')
        if files:
            path, = files
            if path.is_symlink() or not path.is_file():
                raise RuntimeError('Invalid MangoHud log')
            current = progress(path)
            if current:
                identity = path, path.stat().st_ino
                if first is None:
                    first = identity, current
                elif identity != first[0] or current[0] < first[1][0] or current[1] < first[1][1]:
                    raise RuntimeError('MangoHud log restarted')
                elif current[0] > first[1][0] and current[1] > first[1][1]:
                    print('MangoHud growth', path.name, first[1], current, flush=True)
                    return playable(folder.parent, proc, start)
        time.sleep(.2)
    raise TimeoutError('No growing per-frame MangoHud CSV. JFR withheld.')
