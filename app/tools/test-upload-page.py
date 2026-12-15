#!/usr/bin/env python3
"""Tests the phone's photo page in a real browser (headless Chrome): choose a photo, drag and zoom it, check the square that would be sent, upload it.
usage: test-upload-page.py [--shots DIR]   (needs Google Chrome, a JDK and app/build/test from test/run.sh)
The page is the exact one the car serves (UploadPageTest dumps it from UploadServer); a test script is appended to a COPY of it. --shots also
writes phone-sized screenshots (light and dark, three states) for a person to look at."""
import json, os, re, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.abspath(__file__)); APP = os.path.join(HERE, '..')
CHROME = os.environ.get('CHROME', '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome')
JAVA = os.environ.get('JAVA_HOME', '/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home') + '/bin/java'
shots = sys.argv[sys.argv.index('--shots') + 1] if '--shots' in sys.argv else None
if not os.path.exists(CHROME): sys.exit('SKIP no Google Chrome at %s (set CHROME)' % CHROME)
t = tempfile.mkdtemp()
page = os.path.join(t, 'page.html')
subprocess.run([JAVA, '-cp', os.path.join(APP, 'build', 'test'), 'com.chrisfriday.driverprofiles.profiles.UploadPageTest', page, 'Photo for Chris', '#6366f1', '#3a46b8', '#aab2ff'], check=True)
TEST = r'''
<script>
(function(){
  var R = {}, $ = function (i) { return document.getElementById(i); };
  function out() { if ($('result')) return; var o = document.createElement('pre'); o.id = 'result'; o.textContent = JSON.stringify(R); document.body.appendChild(o); }
  window.addEventListener('error', function (e) { R.scriptError = e.message; });
  window.addEventListener('unhandledrejection', function (e) { R.rejection = String(e.reason); });
  setTimeout(function () { R.timedOut = 'the test script did not reach its end'; out(); }, 30000);
  function pixel(blob, x, y, cb) { R.pixelCalled = true; var i = new Image(); i.onload = function () { var c = document.createElement('canvas'); c.width = i.naturalWidth; c.height = i.naturalHeight; var g = c.getContext('2d'); g.drawImage(i, 0, 0);
    var d = g.getImageData(x, y, 1, 1).data; cb([d[0], d[1], d[2]], i.naturalWidth, i.naturalHeight); }; i.onerror = function () { R.decodeError = true; }; i.src = URL.createObjectURL(blob); }
  function red(p) { return p[0] > 150 && p[2] < 100; } function blue(p) { return p[2] > 150 && p[0] < 100; }
  var src = document.createElement('canvas'); src.width = 800; src.height = 400; var sg = src.getContext('2d');
  sg.fillStyle = '#f00'; sg.fillRect(0, 0, 400, 400); sg.fillStyle = '#00f'; sg.fillRect(400, 0, 400, 400);
  var posted = null; window.fetch = function (u, o) { posted = { url: u, type: o.body.type, size: o.body.size, body: o.body }; return Promise.resolve({ ok: true, text: function () { return Promise.resolve('ok'); } }); };
  src.toBlob(function (png) {
    var file = new File([png], 'wide.png', { type: 'image/png' }), dt = new DataTransfer(); dt.items.add(file); $('f').files = dt.files; $('f').dispatchEvent(new Event('change'));
    setTimeout(function () {
      var st = __crop.state();
      R.editorShown = $('editor').style.display === 'block'; R.introHidden = $('intro').style.display === 'none'; R.goEnabled = !$('go').disabled && $('go').style.display !== 'none';
      R.pickHidden = $('pick').style.display === 'none'; R.minIsCover = Math.abs(st.min - st.S / 400) < 1e-6; R.centred = Math.abs(st.tx - (st.S - 800 * st.sc) / 2) < 1e-6 && st.ty === 0;
      var p0 = __crop.params(); R.centredParams = Math.abs(p0.cx - 0.5) < 1e-6 && Math.abs(p0.cy - 0.5) < 1e-6 && Math.abs(p0.z - 1) < 1e-6;
      var r = $('stage').getBoundingClientRect(), y = r.top + r.height / 2;
      function pe(t, x) { $('stage').dispatchEvent(new PointerEvent(t, { pointerId: 1, clientX: x, clientY: y, bubbles: true })); }
      var before = __crop.state().tx; pe('pointerdown', r.left + 100); pe('pointermove', r.left + 160); pe('pointerup', r.left + 160);
      R.dragMoved = __crop.state().tx > before;
      __crop.pan(10000, 0); R.clampedLeft = __crop.state().tx === 0; var p1 = __crop.params(); R.panLeftParams = Math.abs(p1.cx - 0.25) < 1e-6 && Math.abs(p1.cy - 0.5) < 1e-6;
      __crop.pan(-100000, 0); R.clampedRight = Math.abs(__crop.state().tx - (st.S - 800 * st.sc)) < 1e-6; var p2 = __crop.params(); R.panRightParams = Math.abs(p2.cx - 0.75) < 1e-6;
      __crop.zoomTo(2); var z = __crop.state(); R.zoomed = Math.abs(z.sc - 2 * z.min) < 1e-6 && Math.abs(z.sc * 400 - 2 * st.S) < 1e-6; R.zoomParam = Math.abs(__crop.params().z - 2) < 1e-6; R.sliderFollows = Number($('zoom').value) === 33;
      $('zoom').value = 100; $('zoom').dispatchEvent(new Event('input')); R.maxZoom = Math.abs(__crop.state().sc - 4 * z.min) < 1e-6;
      $('zoom').value = 0; $('zoom').dispatchEvent(new Event('input')); R.minZoom = Math.abs(__crop.state().sc - z.min) < 1e-6;
      __crop.pan(10000, 0); __crop.zoomTo(1);
              $('go').click();
              setTimeout(function () { R.posted = posted && posted.url.indexOf('/up?cx=') > 0 && posted.type === 'image/jpeg' && posted.size > 1000 && posted.size < 900000;
                var q = posted ? posted.url.split('?')[1] : ''; R.paramsSent = /cx=0\.2500&cy=0\.5000&z=1\.000/.test(q);
                R.doneShown = $('done').style.display === 'block'; R.buttonsGone = $('go').style.display === 'none' && $('again').style.display === 'none';
                var i = new Image(); i.onload = function () { R.sentOriginalSize = i.naturalWidth === 800 && i.naturalHeight === 400;
                  var c = document.createElement('canvas'); c.width = 800; c.height = 400; var g = c.getContext('2d'); g.drawImage(i, 0, 0); var a = g.getImageData(100, 200, 1, 1).data, b = g.getImageData(700, 200, 1, 1).data;
                  R.sentWholePicture = a[0] > 150 && b[2] > 150; out(); }; i.onerror = function () { R.sentDecodes = false; out(); }; i.src = URL.createObjectURL(posted.body); }, 3000);
    }, 300); });
})();
</script>'''
html = open(page, encoding='utf-8').read().replace('</body>', TEST + '</body>')
tp = os.path.join(t, 'test.html'); open(tp, 'w', encoding='utf-8').write(html)
out = subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--allow-file-access-from-files', '--virtual-time-budget=40000', '--window-size=500,900', '--dump-dom', 'file://' + tp], capture_output=True, text=True, timeout=60).stdout
m = re.search(r'<pre id="result">(.*?)</pre>', out, re.S)
fails = 0
if not m: print('FAIL the browser test did not finish (no result)'); sys.exit(1)
R = json.loads(m.group(1).replace('&quot;', '"').replace('&amp;', '&'))
for k, v in R.items():
    ok = v is True
    print(('PASS ' if ok else 'FAIL ') + k + ('' if ok else ' = %s' % v)); fails += not ok
if shots:
    os.makedirs(shots, exist_ok=True)
    # phone-sized frames (an iframe 390 wide) for a person to look at: the first screen and the editor, light and dark
    img = os.path.join(t, 'photo.png')
    for mode in ('light', 'dark'):
        for state in ('start', 'edit'):
            h = open(page, encoding='utf-8').read()
            if state == 'edit':
                demo = r'''<script>(function(){var c=document.createElement('canvas');c.width=1000;c.height=1400;var g=c.getContext('2d');var gr=g.createLinearGradient(0,0,1000,1400);gr.addColorStop(0,'#f5a65b');gr.addColorStop(1,'#a23b9f');g.fillStyle=gr;g.fillRect(0,0,1000,1400);
g.fillStyle='#f1c9a5';g.beginPath();g.ellipse(520,520,230,290,0,0,7);g.fill();g.fillStyle='#3b2a24';g.beginPath();g.ellipse(520,360,240,150,0,0,7);g.fill();g.fillStyle='#fff';g.fillRect(250,900,540,500);
var i=new Image();i.onload=function(){__crop.load(i);__crop.pan(40,60)};i.src=c.toDataURL();})();</script>'''
                h = h.replace('</body>', demo + '</body>')
            f = os.path.join(t, 'shot-%s-%s.html' % (mode, state)); open(f, 'w', encoding='utf-8').write(h)
            wrap = os.path.join(t, 'wrap.html'); open(wrap, 'w').write('<body style="margin:0;background:#777"><iframe src="%s" style="border:0;width:390px;height:780px;display:block;margin:10px auto"></iframe></body>' % os.path.basename(f))
            subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--allow-file-access-from-files', '--virtual-time-budget=3000', '--window-size=520,820', '--blink-settings=preferredColorScheme=%d' % (1 if mode == 'dark' else 0), '--screenshot=' + os.path.join(shots, 'upload-%s-%s.png' % (mode, state)), 'file://' + wrap], capture_output=True)
    print('screenshots in', shots)
print('failures: %d' % fails); sys.exit(1 if fails else 0)
