"""Draws the knots into the app: python3 tools/knots/export.py [knot ...] → assets/knots/<knot>_<step>.webp (needs numpy, pillow)."""
import glob, os, sys
import knots
from rope import picture, report
dst = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/assets/knots'); os.makedirs(dst, exist_ok=True)
for name in sys.argv[1:] or knots.K:
    for f in glob.glob(f'{dst}/{name}_*.webp'): os.remove(f)
    fr = knots.K[name]()
    for n, f in enumerate(fr, 1): picture(**f).save(f'{dst}/{name}_{n}.webp', quality=82, method=6)
    print(name, len(fr), 'steps')
