// 모든 화면 공통 동작 (Content-Security-Policy 때문에 HTML 안에 스크립트를 쓰지 않는다)
//  data-confirm="질문"      : 폼 제출·버튼 누름 전에 확인
//  data-require="입력칸 id"  : 그 칸이 비어 있으면 data-require-msg 를 보여 주고 멈춤
//  data-require-checked="선택자" : 고른 것이 없으면 data-require-msg 를 보여 주고 멈춤
//  data-autosubmit          : 값이 바뀌면 폼 제출
//  data-print               : 인쇄
(function () {
  function check(el) {
    var req = el.getAttribute('data-require');
    if (req) {
      var f = document.getElementById(req);
      if (f && !f.value.trim()) {
        alert(el.getAttribute('data-require-msg') || '내용을 입력하세요.');
        f.focus();
        return false;
      }
    }
    var sel = el.getAttribute('data-require-checked');
    if (sel && !document.querySelector(sel)) {
      alert(el.getAttribute('data-require-msg') || '하나 이상 고르세요.');
      return false;
    }
    var q = el.getAttribute('data-confirm');
    return !q || confirm(q);
  }
  document.addEventListener('submit', function (e) {
    var form = e.target;
    if (form.hasAttribute && form.hasAttribute('data-confirm') && !check(form)) {
      e.preventDefault();
    }
  }, true);
  document.addEventListener('click', function (e) {
    var el = e.target.closest ? e.target.closest('button[data-confirm], a[data-confirm], input[data-confirm], button[data-require], button[data-require-checked]') : null;
    if (el && !check(el)) {
      e.preventDefault();
      e.stopPropagation();
      return;
    }
    if (e.target.closest && e.target.closest('[data-print]')) {
      window.print();
    }
  }, true);
  document.addEventListener('change', function (e) {
    if (e.target.hasAttribute && e.target.hasAttribute('data-autosubmit') && e.target.form) {
      e.target.form.submit();
    }
  });
})();

// 자동 로그아웃: 남은 시간 표시, 1분 전 경고·연장, 시간이 다 되면 로그인 화면으로
(function () {
  var box = document.querySelector('.session-timer');
  if (!box) { return; }
  var total = parseInt(box.getAttribute('data-timeout'), 10) * 1000;
  var left = box.querySelector('.session-left');
  var KEY = 'hjn-last-activity';
  function now() { return Date.now(); }
  function mark() { try { localStorage.setItem(KEY, String(now())); } catch (e) { /* 저장 못 해도 이 창 기준으로 센다 */ } }
  var last = now();
  mark();
  function lastActivity() {
    var v = 0;
    try { v = parseInt(localStorage.getItem(KEY) || '0', 10); } catch (e) { v = 0; }
    return Math.max(last, v || 0); // 다른 창에서 일한 시간도 반영
  }
  var warned = false, banner = null;
  function warn(on) {
    if (on && !banner) {
      banner = document.createElement('div');
      banner.className = 'session-warning';
      banner.setAttribute('role', 'alert');
      banner.innerHTML = '1분 뒤 자동으로 로그아웃됩니다. 계속 쓰려면 <button type="button" class="btn btn-primary btn-sm">로그인 연장</button>';
      banner.querySelector('button').addEventListener('click', extend);
      document.body.appendChild(banner);
    } else if (!on && banner) {
      banner.remove();
      banner = null;
    }
  }
  function extend() {
    fetch(box.getAttribute('data-ping'), { credentials: 'same-origin', cache: 'no-store' })
      .then(function (r) {
        if (r.ok) { last = now(); mark(); warned = false; warn(false); }
        else { location.href = box.getAttribute('data-expired'); }
      });
  }
  box.addEventListener('click', extend);
  var shown = '';
  function tick() {
    var remain = total - (now() - lastActivity());
    if (remain <= 0) { location.href = box.getAttribute('data-expired'); return; }
    var s = Math.ceil(remain / 1000);
    // 5분이 넘게 남았으면 분 단위로만 고쳐 그린다 (저사양 휴대폰에서 매초 다시 그리지 않게)
    var text = s > 300 ? Math.ceil(s / 60) + '분' : Math.floor(s / 60) + ':' + ('0' + (s % 60)).slice(-2);
    if (text !== shown) { left.textContent = text; shown = text; }
    var soon = s <= 60;
    if (soon !== box.classList.contains('soon')) box.classList.toggle('soon', soon);
    if (soon && !warned) { warned = true; warn(true); }
    if (!soon && warned) { warned = false; warn(false); }
  }
  // 글을 쓰는 동안(화면 요청 없이 입력만 할 때)에도 로그인을 이어 준다: 5분에 한 번만 서버에 알린다
  var lastPing = now();
  function busy() {
    if (now() - lastPing < 5 * 60 * 1000 || warned) return;
    lastPing = now();
    fetch(box.getAttribute('data-ping'), { credentials: 'same-origin', cache: 'no-store' })
      .then(function (r) { if (r.ok) { last = now(); mark(); } })
      .catch(function () { /* 연결이 잠깐 끊겨도 다음 입력 때 다시 */ });
  }
  document.addEventListener('input', busy, { passive: true });
  document.addEventListener('keydown', busy, { passive: true });
  var timer = null;
  function run() {
    if (timer) { clearInterval(timer); timer = null; }
    if (document.hidden) return; // 다른 앱으로 가 있는 동안은 멈춘다 (배터리·CPU 절약)
    tick();
    timer = setInterval(tick, 1000);
  }
  document.addEventListener('visibilitychange', run);
  run();
})();

// 민원 처리: 추천 담당자 누르면 담당자 칸을 고르고, 답변 문구를 고르면 결과 칸 끝에 넣는다
(function () {
  document.querySelectorAll('[data-pick-select]').forEach(function (b) {
    b.addEventListener('click', function () {
      var sel = document.getElementById(b.getAttribute('data-pick-select'));
      if (sel) { sel.value = b.getAttribute('data-value'); sel.focus(); }
    });
  });
  document.querySelectorAll('select[data-fill-target]').forEach(function (sel) {
    sel.addEventListener('change', function () {
      var t = document.getElementById(sel.getAttribute('data-fill-target'));
      if (!t || !sel.value) return;
      t.value = t.value ? t.value.replace(/\s+$/, '') + '\n\n' + sel.value : sel.value;
      sel.value = '';
      t.focus();
    });
  });
})();

// 안티바이러스 프로그램: 설치 확인 주소가 있으면 이 PC 에서 프로그램이 실제로 응답하는지 본 뒤에만 '설치했습니다'를 보낸다
(function () {
  document.querySelectorAll('form[data-check-url]').forEach(function (form) {
    var url = form.getAttribute('data-check-url');
    if (!url) return;
    var checked = false;
    form.addEventListener('submit', function (e) {
      if (checked) return;
      e.preventDefault();
      var btn = form.querySelector('button');
      if (btn) { btn.disabled = true; btn.textContent = '설치 확인 중…'; }
      var done = false;
      var timer = setTimeout(function () { fail(); }, 4000);
      function fail() {
        if (done) return; done = true;
        if (btn) { btn.disabled = false; btn.textContent = '설치했습니다'; }
        alert((form.getAttribute('data-check-name') || '안티바이러스 프로그램') + '이(가) 이 PC에서 실행 중이 아닙니다. 설치한 뒤 실행하고 다시 누르세요.');
      }
      fetch(url, { mode: 'no-cors', cache: 'no-store', credentials: 'omit' })
        .then(function () { if (done) return; done = true; clearTimeout(timer); checked = true; form.submit(); })
        .catch(function () { clearTimeout(timer); fail(); });
    });
  });
})();

// 휴대폰에서 표를 카드처럼 보이게: 머리글 이름을 칸마다 data-label 로 붙이고, 옆으로 넘치는 표 영역은 키보드로도 움직일 수 있게
(function () {
  document.querySelectorAll('table.list').forEach(function (t) {
    var heads = [];
    t.querySelectorAll('thead th').forEach(function (th) { heads.push((th.textContent || '').trim()); });
    if (heads.length) {
      t.querySelectorAll('tbody tr').forEach(function (tr) {
        var i = 0;
        tr.querySelectorAll('td').forEach(function (td) {
          if (!td.hasAttribute('data-label') && heads[i]) td.setAttribute('data-label', heads[i]);
          i += td.colSpan || 1;
        });
      });
      t.classList.add('stacked');
    }
    var wrap = t.closest('.table-wrap');
    if (wrap) {
      if (heads.length) wrap.classList.add('stacked');
      if (!wrap.hasAttribute('tabindex')) { wrap.setAttribute('tabindex', '0'); wrap.setAttribute('role', 'region'); wrap.setAttribute('aria-label', '표'); }
    }
  });
})();

// 화면 색 바꾸기: 자동(기기 설정) → 밝게 → 어둡게 → 자동
(function () {
  var KEY = 'hjn-theme';
  var root = document.documentElement;
  var NAMES = { auto: '자동', light: '밝게', dark: '어둡게' };
  function current() { return root.getAttribute('data-theme') || 'auto'; }
  function label() {
    var t = current();
    var bs = document.querySelectorAll('[data-theme-toggle]');
    for (var i = 0; i < bs.length; i++) {
      bs[i].querySelector('[data-theme-name]').textContent = NAMES[t];
      bs[i].setAttribute('aria-label', '화면 색: ' + NAMES[t] + ' (누르면 바뀝니다)');
      bs[i].setAttribute('title', '화면 색: ' + NAMES[t] + ' (자동 → 밝게 → 어둡게)');
    }
  }
  document.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('[data-theme-toggle]') : null;
    if (!b) return;
    var next = { auto: 'light', light: 'dark', dark: 'auto' }[current()];
    if (next === 'auto') root.removeAttribute('data-theme'); else root.setAttribute('data-theme', next);
    try { if (next === 'auto') window.localStorage.removeItem(KEY); else window.localStorage.setItem(KEY, next); } catch (err) { /* 저장 못 해도 이 화면에서는 바뀜 */ }
    label();
  });
  label();
})();

// 서식 찾기: 입력하는 대로 목록 상자의 선택지를 거른다 (띄어쓰기·대소문자 무시). 스크립트가 없어도 '찾기' 단추로 된다
(function () {
  var inputs = document.querySelectorAll('[data-filter-select]');
  Array.prototype.forEach.call(inputs, function (input) {
    var sel = document.getElementById(input.getAttribute('data-filter-select'));
    if (!sel) return;
    var count = document.querySelector('[data-filter-count="' + sel.id + '"]');
    var opts = Array.prototype.slice.call(sel.options, 1);
    var norm = function (s) { return (s || '').toLowerCase().replace(/\s+/g, ''); };
    var first = sel.options[0].textContent;
    input.addEventListener('input', function () {
      var words = input.value.trim().toLowerCase().split(/\s+/).map(norm).filter(Boolean);
      var shown = 0;
      opts.forEach(function (o) {
        var t = norm(o.textContent);
        var ok = words.every(function (w) { return t.indexOf(w) >= 0; });
        o.hidden = !ok;
        o.disabled = !ok;
        if (ok) shown++;
      });
      if (sel.selectedOptions.length && sel.selectedOptions[0].hidden) sel.selectedIndex = 0;
      sel.options[0].textContent = words.length ? '이름에 맞는 서식 ' + shown + '개 (본문까지 찾으려면 찾기)' : first;
      if (count && words.length) count.textContent = '이름에 ‘' + input.value.trim() + '’이(가) 들어간 서식 ' + shown + '개. 품목·내용까지 찾으려면 찾기를 누르세요.';
    });
  });
})();

// 금액 칸 규격화: 1,200,000 · 120만 · 1억 2천만 처럼 적어도 칸을 벗어나면 1,200,000 꼴로 바꾸고, 아래에 한글 금액을 보여 준다.
// 서버도 같은 규칙으로 읽으므로 스크립트가 없어도 된다.
(function () {
  var SEL = 'input[data-money], input[name=amount], input[name=unitPrice], input[name=estimatedAmount], input[name=deposit], '
    + 'input[name=annualFee], input[name=appraised], input[name=price], input[name=fee], input[name=budget], input[name=cost], input[name=fine]';
  function parse(v) {
    var t = String(v || '').replace(/일금|₩|￦|원정?$|\s|,/g, '');
    if (!t) return null;
    if (/^\d{1,15}$/.test(t)) return Number(t);
    var re = /(\d+(?:\.\d+)?)(조|억|만|천|백|십)?|(조|억|만)/g, m, total = 0, group = 0, pos = 0;
    var BIG = { '조': 1e12, '억': 1e8, '만': 1e4 }, SMALL = { '천': 1000, '백': 100, '십': 10 };
    while ((m = re.exec(t)) !== null) {
      if (m.index !== pos) return NaN;
      pos = re.lastIndex;
      if (m[3]) { if (!group) return NaN; total += group * BIG[m[3]]; group = 0; continue; }
      var n = Number(m[1]);
      if (!m[2]) group += n;
      else if (BIG[m[2]]) { total += (group + n) * BIG[m[2]]; group = 0; }
      else group += n * SMALL[m[2]];
    }
    if (pos !== t.length) return NaN;
    total += group;
    return Math.round(total) === total && total <= 999999999999999 ? total : NaN;
  }
  var D = ['', '일', '이', '삼', '사', '오', '육', '칠', '팔', '구'], S = ['', '십', '백', '천'], B = ['', '만', '억', '조'];
  function korean(n) {
    if (n === 0) return '영';
    var out = '', g = 0;
    while (n > 0 && g < B.length) {
      var part = n % 10000, ps = '';
      for (var i = 3; i >= 0; i--) { var d = Math.floor(part / Math.pow(10, i)) % 10; if (d) ps += D[d] + S[i]; }
      if (part) out = ps + B[g] + out;
      n = Math.floor(n / 10000); g++;
    }
    return out;
  }
  Array.prototype.forEach.call(document.querySelectorAll(SEL), function (input) {
    if (input.type === 'hidden' || input.getAttribute('data-money') === 'off') return;
    var hint = document.createElement('small');
    hint.className = 'money-hint';
    hint.setAttribute('aria-live', 'polite');
    input.insertAdjacentElement('afterend', hint);
    function show(fix) {
      var raw = input.value.trim();
      var neg = /^[-−]/.test(raw);
      var v = parse(neg ? raw.slice(1) : raw);
      if (v === null) { hint.textContent = ''; input.setCustomValidity(''); return; }
      if (isNaN(v)) { hint.textContent = '금액을 숫자로 적어 주세요 (예: 1,200,000 또는 120만)'; hint.classList.add('bad'); input.setCustomValidity('금액을 숫자로 적어 주세요'); return; }
      hint.classList.remove('bad');
      input.setCustomValidity('');
      hint.textContent = (neg ? '마이너스 ' : '') + '일금 ' + korean(v) + '원 (₩' + v.toLocaleString('ko-KR') + ')';
      if (fix) input.value = (neg ? '-' : '') + v.toLocaleString('ko-KR');
    }
    input.addEventListener('input', function () { show(false); });
    input.addEventListener('blur', function () { show(true); });
    if (input.value) show(true);
  });
})();

// 물품 분류: 고른 분류에 맞는 규격 예시를 보여 주고, 도서일 때만 ISBN 칸을 필수로
(function () {
  var cat = document.querySelector('[data-asset-category]');
  if (!cat) return;
  var spec = document.getElementById('asp');
  var isbnField = document.querySelector('[data-isbn-field]');
  var isbn = document.getElementById('aisbn');
  var unit = document.getElementById('aun');
  function apply() {
    var o = cat.options[cat.selectedIndex];
    if (spec && o) spec.placeholder = o.getAttribute('data-spec-hint') || '';
    var book = cat.value === '도서';
    if (isbnField) isbnField.hidden = !book;
    if (isbn) { isbn.required = book; if (!book) isbn.value = ''; }
    if (book && unit && unit.value === '개') unit.value = '권';
  }
  cat.addEventListener('change', apply);
  apply();
  // ISBN 확인 숫자 바로 검사
  if (isbn) {
    var msg = document.createElement('small');
    msg.className = 'money-hint';
    isbn.insertAdjacentElement('afterend', msg);
    isbn.addEventListener('input', function () {
      var t = isbn.value.toUpperCase().replace(/ISBN|[\s\-:]/g, ''), ok = false;
      if (/^\d{13}$/.test(t)) {
        var s = 0; for (var i = 0; i < 12; i++) s += (+t[i]) * (i % 2 ? 3 : 1);
        ok = (10 - s % 10) % 10 === +t[12] && /^97[89]/.test(t);
      } else if (/^\d{9}[\dX]$/.test(t)) {
        var s2 = 0; for (var j = 0; j < 9; j++) s2 += (+t[j]) * (10 - j);
        ok = (s2 + (t[9] === 'X' ? 10 : +t[9])) % 11 === 0;
      }
      msg.textContent = !t ? '' : ok ? '올바른 ISBN 입니다.' : 'ISBN 숫자가 맞지 않습니다. 다시 확인해 주세요.';
      msg.classList.toggle('bad', !!t && !ok);
      isbn.setCustomValidity(t && !ok ? 'ISBN 숫자가 맞지 않습니다' : '');
    });
  }
})();

// 전화번호·사업자등록번호 규격화: 칸을 벗어나면 010-1234-5678 · 123-45-67891 꼴로 맞추고, 사업자등록번호는 확인 숫자도 본다
(function () {
  function tel(v) {
    var n = v.replace(/\D/g, '');
    if (/^02/.test(n)) {
      if (n.length === 9) return n.slice(0, 2) + '-' + n.slice(2, 5) + '-' + n.slice(5);
      if (n.length === 10) return n.slice(0, 2) + '-' + n.slice(2, 6) + '-' + n.slice(6);
    } else if (/^(1[5-9]\d\d)/.test(n) && n.length === 8) {
      return n.slice(0, 4) + '-' + n.slice(4);
    } else if (n.length === 10) {
      return n.slice(0, 3) + '-' + n.slice(3, 6) + '-' + n.slice(6);
    } else if (n.length === 11) {
      return n.slice(0, 3) + '-' + n.slice(3, 7) + '-' + n.slice(7);
    }
    return v.trim();
  }
  Array.prototype.forEach.call(document.querySelectorAll('input[type=tel], input[name=phone], input[name=mobile], input[name=contact][inputmode=tel]'), function (i) {
    i.addEventListener('blur', function () { if (i.value) i.value = tel(i.value); });
  });
  var W = [1, 3, 7, 1, 3, 7, 1, 3, 5];
  function bizOk(d) {
    if (!/^\d{10}$/.test(d)) return false;
    var s = 0;
    for (var k = 0; k < 9; k++) s += (+d[k]) * W[k];
    s += Math.floor((+d[8]) * 5 / 10);
    return (10 - s % 10) % 10 === +d[9];
  }
  Array.prototype.forEach.call(document.querySelectorAll('input[name=bizNo], input[name=partyBizNo]'), function (i) {
    var msg = document.createElement('small');
    msg.className = 'money-hint';
    i.insertAdjacentElement('afterend', msg);
    function check(fix) {
      var d = i.value.replace(/[\s\-]/g, '');
      if (!d) { msg.textContent = ''; i.setCustomValidity(''); return; }
      var ok = bizOk(d);
      msg.textContent = ok ? '올바른 사업자등록번호입니다.' : '사업자등록번호가 맞지 않습니다 (000-00-00000).';
      msg.classList.toggle('bad', !ok);
      i.setCustomValidity(ok ? '' : '사업자등록번호가 맞지 않습니다');
      if (ok && fix) i.value = d.slice(0, 3) + '-' + d.slice(3, 5) + '-' + d.slice(5);
    }
    i.addEventListener('input', function () { check(false); });
    i.addEventListener('blur', function () { check(true); });
  });
})();

// 단위 환산: 고른 종류의 단위만 보여 준다
(function () {
  var kind = document.querySelector('[data-unit-kind]');
  if (!kind) return;
  var lists = [document.querySelector('[data-unit-from]'), document.querySelector('[data-unit-to]')];
  function apply() {
    lists.forEach(function (sel, idx) {
      if (!sel) return;
      var first = null, count = 0;
      Array.prototype.forEach.call(sel.options, function (o) {
        var ok = o.getAttribute('data-kind') === kind.value;
        o.hidden = !ok; o.disabled = !ok;
        if (ok) { count++; if (!first || (idx === 1 && count === 2)) first = o; }
      });
      if (sel.selectedOptions.length && sel.selectedOptions[0].hidden && first) sel.value = first.value;
    });
  }
  kind.addEventListener('change', apply);
  apply();
})();

// 오래 걸리는 제출(증명서 발급 등): 누르면 단추를 잠그고 '…하는 중' 으로 바꿔 두 번 누르지 않게 한다
(function () {
  document.addEventListener('submit', function (e) {
    var form = e.target;
    if (!form || !form.hasAttribute || !form.hasAttribute('data-busy') || e.defaultPrevented) return;
    var btn = form.querySelector('button[type="submit"]');
    if (!btn) return;
    btn.textContent = form.getAttribute('data-busy') || '처리하는 중…';
    btn.setAttribute('aria-busy', 'true');
    setTimeout(function () { btn.disabled = true; }, 0); // 제출이 먼저 나가게 한 박자 뒤에 잠근다
  });
})();
