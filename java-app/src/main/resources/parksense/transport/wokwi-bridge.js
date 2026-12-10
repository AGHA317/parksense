// ParkSense <-> wokwi.com bridge, runs in the Wokwi tab. Served by the app at /bridge.js.
// Serial Monitor lines -> POST /rx, commands from GET /tx -> typed into the monitor.
(function () {
  'use strict';
  var BASE = 'http://127.0.0.1:__PORT__';
  var MONITOR = '[class*="serial-monitor_serialMonitor"]';

  // pasting the loader twice stops the old copy first
  if (window.__parksenseBridge) window.__parksenseBridge.stop();
  var state = { running: true, connected: false, rx: 0, tx: 0 };
  window.__parksenseBridge = { stop: function () { state.running = false; badge.remove(); } };

  // status badge
  var badge = document.createElement('div');
  badge.style.cssText = 'position:fixed;right:12px;bottom:12px;z-index:99999;padding:6px 10px;' +
    'border-radius:6px;font:12px/1.3 monospace;color:#fff;box-shadow:0 2px 8px rgba(0,0,0,.3);' +
    'cursor:pointer;background:#666';
  badge.title = 'ParkSense bridge - click to stop';
  badge.onclick = function () { window.__parksenseBridge.stop(); };
  document.body.appendChild(badge);
  function showStatus() {
    badge.style.background = state.connected ? '#1F4FA3' : '#B3261E';
    badge.textContent = state.connected
      ? 'ParkSense bridge: connected  ↓' + state.rx + ' ↑' + state.tx
      : 'ParkSense bridge: waiting for the ParkSense app…';
  }
  showStatus();

  // Wokwi's Serial Monitor: <pre> with the output, <input> for typing
  function output() {
    var m = document.querySelector(MONITOR);
    return m ? m.querySelector('pre') : null;
  }
  function input() {
    var m = document.querySelector(MONITOR);
    return m ? m.querySelector('input:not([type]), input[type="text"]') : null;
  }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

  // arduino -> app. Skip old history, the app sends GET_STATE anyway.
  var TAIL = 48;
  var pre0 = output();
  var seen = pre0 ? pre0.textContent.length : 0;
  var tail = pre0 ? pre0.textContent.slice(-TAIL) : '';
  var partial = '';
  var outbox = [];

  function collect() {
    var pre = output();
    if (!pre) return;
    var text = pre.textContent;
    // monitor gets cleared/trimmed, so re-sync on the last chars we saw
    if (tail && text.substr(seen - tail.length, tail.length) !== tail) {
      var i = text.lastIndexOf(tail);
      seen = i >= 0 ? i + tail.length : 0;
      if (i < 0) partial = '';
    }
    if (text.length <= seen) return;
    var chunk = text.slice(seen);
    seen = text.length;
    tail = text.slice(-TAIL);
    var parts = (partial + chunk).split('\n');
    partial = parts.pop();
    parts.forEach(function (l) {
      l = l.replace(/\r$/, '');
      if (l) outbox.push(l);
    });
  }

  // every 40 ms: send new monitor lines to the app
  async function rxLoop() {
    while (state.running) {
      collect();
      if (outbox.length) {
        var lines = outbox.splice(0, outbox.length);
        try {
          await fetch(BASE + '/rx', { method: 'POST', body: lines.join('\n') });
          state.rx += lines.length;
          state.connected = true;
        } catch (e) {
          state.connected = false;
        }
        showStatus();
      }
      await sleep(40);
    }
  }

  // app -> arduino
  // Wokwi's input is a React field: set the value and fake an Enter press
  // (React needs charCode 13, a plain keyCode isn't enough)
  function type(line) {
    var box = input();
    if (!box) return false;
    box.value = line;
    box.dispatchEvent(new KeyboardEvent('keypress', {
      key: 'Enter', code: 'Enter', keyCode: 13, charCode: 13, which: 13, bubbles: true, cancelable: true }));
    return true;
  }

  // long poll: the app holds the request open until it has commands (or 10 s pass)
  async function txLoop() {
    while (state.running) {
      try {
        var r = await fetch(BASE + '/tx', { cache: 'no-store' });
        state.connected = true;
        if (r.status === 200) {
          var text = await r.text();
          var cmds = text.split('\n').filter(Boolean);
          for (var k = 0; k < cmds.length && state.running; k++) {
            if (type(cmds[k])) state.tx++;
            await sleep(25);
          }
        }
      } catch (e) {
        state.connected = false;
        showStatus();
        await sleep(1000);              // app not up yet
      }
      showStatus();
    }
  }

  rxLoop();
  txLoop();
  console.log('[ParkSense] bridge started, talking to ' + BASE);
})();
