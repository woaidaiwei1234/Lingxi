/* Lingxi v1.0.16 Interaction Engine (supports all 6 roles incl. DeepSeek-chan & Oliya):
 * 1. Direct Live2D touch zones (head pat, cheek poke combo, long-press hug) + native haptics + particles.
 * 2. Physical posture reactions (shake dizzy + face-down instant quiet).
 * 3. Plan C conversational vision (auto single-shot YOLOX capture on look/desk intents + quick look button).
 * 4. Ambient Desk Mode (full-screen companion clock + Pomodoro focus timer + presence state machine).
 */
(function () {
  'use strict';

  var ROLE_LINES = {
    cyannyan: {
      pat: ['笨、笨蛋，别乱摸我耳朵啦……', '哼，也就给你摸一下下哦。', '再摸下去头发都要乱掉啦……'],
      poke: ['干嘛戳我脸呀！', '喂！我又不是软糖！'],
      pokeAngry: ['哼！再戳我可真咬你了哦！', '够了啦！脸都要被你戳红了！'],
      hug: ['……好啦，乖乖靠一会儿也没关系。', '累了吗？那我就安静陪你一会儿。'],
      shake: ['哇啊——别晃了！头要晕成圈圈眼啦！', '地震了吗？！快把手机放稳啦笨蛋！'],
      focusDone: '专注时间到啦！哼，表现得还不错嘛，快起来喝口水歇会儿。',
      returnMorning: '早安呀，新的一天我可一直守在桌边呢。',
      returnDay: '你回来啦？哼，我才没有一直在看门口呢。',
      returnNight: '这么晚还回来坐着呀，别太拼啦。',
      sedentary: '坐了好一会儿啦，稍微站起来活动下肩膀吧？'
    },
    hiyori: {
      pat: ['嘿嘿，摸摸头充能完毕！', '心情一下子变好了呢～', '再来一下也可以哦！'],
      poke: ['诶嘿，戳到脸颊啦！', '是在叫我吗？'],
      pokeAngry: ['唔～脸颊都被捏鼓起来啦！', '坏蛋，反击警告哦！'],
      hug: ['抱抱～一切都会慢慢好起来的。', '有我在桌边陪着你呢。'],
      shake: ['哇呀呀，天旋地转啦！', '慢点慢点，我快坐不稳啦！'],
      focusDone: '叮咚！专注完成啦，超棒的！奖励你休息五分钟～',
      returnMorning: '早上好呀！今天也要元气满满哦～',
      returnDay: '欢迎回来！刚才去忙什么啦？',
      returnNight: '晚上好呀，辛苦一天啦，早点歇息哦。',
      sedentary: '已经专注很久啦，喝口水眨眨眼休息一下吧～'
    },
    haru: {
      pat: ['呵呵，动作很轻柔呢。', '谢谢你，感觉很安心。', '这样慢慢相处真好。'],
      poke: ['嗯？想找我说话了吗？', '怎么啦，戳我一下。'],
      pokeAngry: ['再这样调皮，我可要记小本本了哦。', '好啦好啦，别闹了。'],
      hug: ['辛苦了，什么都不用想，先缓一缓吧。', '慢慢呼吸，我在这里。'],
      shake: ['哎呀，拿稳一点，要晃晕啦。', '轻轻放回桌上好不好？'],
      focusDone: '这一段专注圆满结束了，站起来伸个懒腰吧。',
      returnMorning: '早安，今天也请按自己的节奏慢慢来。',
      returnDay: '回来啦，先坐下喘口气吧。',
      returnNight: '夜深了，忙完这一阵就早点休息。',
      sedentary: '坐得有些久了，喝口温水放松一下眼睛吧。'
    },
    tororo: {
      pat: ['呼噜呼噜～喵♡', '喵呜～（舒服地眯起眼睛）', '咪～（把脑袋凑进你手心）'],
      poke: ['喵？（歪头看你）', '咪呜！（轻拍你的手指）'],
      pokeAngry: ['哈——喵！（尾巴炸成鸡毛掸子）', '喵嗷！（一爪子拍开）'],
      hug: ['呼噜……呼噜……（窝成一团）', '喵～（安静贴贴）'],
      shake: ['喵嗷嗷！（死死抱住屏幕边缘）', '咪呜——头晕猫猫！'],
      focusDone: '喵呜～！（敲敲屏幕提醒你休息啦）',
      returnMorning: '喵～（伸了个大懒腰迎接你）',
      returnDay: '咪呜！（摇着尾巴跑过来）',
      returnNight: '呼噜～（安静在台灯下陪着你）',
      sedentary: '喵！（用爪子轻轻推推你的水杯）'
    },
    'deepseek-chan': {
      pat: ['欸，手别动。再搁一会儿。', '好啦，我醒着呢。', '我刚想到哪儿了来着？'],
      poke: ['泡泡差点破了。', '干嘛，想分我一口饭？'],
      pokeAngry: ['再戳就轮到我了。', '等一下，脸只有两边。'],
      hug: ['这边给你腾点地方。', '嗯。歇会儿吧。'],
      shake: ['欸，扶一下我的杯子。', '慢点，差点洒了。'],
      focusDone: '到点了。咱俩歇五分钟？',
      returnMorning: '早。今天你先开工，我再趴两分钟。',
      returnDay: '回来啦。给你留了位置。',
      returnNight: '还在忙啊。别忘了存一下。',
      sedentary: '我去接杯水。你也起来走两步？'
    },
    oliya: {
      pat: ['……手。挡住我看屏幕了。', '龙角就免了。', '只许这一次。'],
      poke: ['有话就说。', '我听着。'],
      pokeAngry: ['适可而止。', '看来你很闲。'],
      hug: ['靠一会儿吧。', '嗯。我在。'],
      shake: ['放稳。', '小心些。'],
      focusDone: '时间到了。先歇一会儿。',
      returnMorning: '早。坐吧。',
      returnDay: '回来了？',
      returnNight: '还不睡？把手头这点做完就收工。',
      sedentary: '已经一小时了。起来走走。'
    }
  };

  var VISION_INTENT_RE = /(看看|瞅瞅|瞧瞧|看一眼|看下|看一下|手里|手上|桌上|桌子|桌边|眼前|镜头|画面里|这是啥|这是什么|什么东西|什么牌子|拿着什么|帮我看)/;

  var activeBubbles = [];
  var nextBubbleSide = 'right';
  var sfxCtx = null;
  var pokeCount = 0;
  var lastPokeAt = 0;
  var deskMode = false;
  var lastFaceSeenAt = Date.now();
  var facePresent = false;
  var continuousSitStart = 0;
  var lastSedentaryTipAt = 0;
  var drowsy = false;
  var pendingVisionResolve = null;
  var lastVisionCache = null;

  var focusDurationSec = 25 * 60;
  var focusRemainingSec = 25 * 60;
  var focusRunning = false;
  var focusEndAt = 0;

  function roleId() {
    var id = (window.lingxiAvatar && window.lingxiAvatar.activeId) || (window.lingxiCharacter && window.lingxiCharacter.id) || 'cyannyan';
    return ROLE_LINES[id] ? id : 'cyannyan';
  }

  var reactions=window.lingxiCompanion.reactions();
  var restUntil=0;
  function quiet() {return focusRunning || reactions.quiet(Date.now());}
  function pick(list) {
    return focusRunning ? '' : reactions.choose(list,Date.now(),Math.random);
  }
  function hear(event) {reactions.hear((event.detail||{}).text||'',Date.now());}
  function resetReactions(){
    reactions=window.lingxiCompanion.reactions();
    restUntil=lastPokeAt=pokeCount=0;
  }
  window.addEventListener('lingxi-thinking',hear);
  window.addEventListener('lingxi-voice-mood',hear);
  ['lingxi-avatar-changed','lingxi-auth-locked','lingxi-visitor-leaving','lingxi-conversation-cleared'].forEach(function(key){
    window.addEventListener(key,resetReactions);
  });

  function haptic(pattern) {
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid.haptic === 'function') {
        LingxiAndroid.haptic(pattern || 'tap');
      }
    } catch (e) {}
  }

  function setTempExpression(name, durationMs) {
    if(quiet())return;
    try {
      if (document.body.classList.contains('call-immersive')) return;
      if (window.lingxiAvatar && typeof window.lingxiAvatar.setExpression === 'function') {
        window.lingxiAvatar.setExpression(name, false);
        clearTimeout(setTempExpression._t);
        setTempExpression._t = setTimeout(function () {
          if (document.body.classList.contains('call-immersive')) return;
          var defName = (window.lingxiCharacter && window.lingxiCharacter.defaultExpression) || 'Tsundere';
          window.lingxiAvatar.setExpression(defName, false);
        }, durationMs || 2600);
      }
    } catch (e) {}
  }

  function playSfx(kind) {
    if(quiet())return;
    try {
      if (document.body.classList.contains('call-immersive')) return;
      var AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      if (!sfxCtx) sfxCtx = new AC();
      if (sfxCtx.state === 'suspended') sfxCtx.resume();
      var now = sfxCtx.currentTime;
      var osc = sfxCtx.createOscillator();
      var gain = sfxCtx.createGain();
      osc.connect(gain);
      gain.connect(sfxCtx.destination);
      if (kind === 'pat') {
        osc.type = 'sine';
        osc.frequency.setValueAtTime(520, now);
        osc.frequency.exponentialRampToValueAtTime(760, now + 0.09);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.linearRampToValueAtTime(0.06, now + 0.015);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.14);
        osc.start(now);
        osc.stop(now + 0.15);
      } else if (kind === 'poke') {
        osc.type = 'triangle';
        osc.frequency.setValueAtTime(420, now);
        osc.frequency.exponentialRampToValueAtTime(640, now + 0.055);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.linearRampToValueAtTime(0.07, now + 0.01);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.09);
        osc.start(now);
        osc.stop(now + 0.1);
      } else if (kind === 'angry') {
        osc.type = 'square';
        osc.frequency.setValueAtTime(680, now);
        osc.frequency.setValueAtTime(500, now + 0.055);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.linearRampToValueAtTime(0.038, now + 0.01);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.13);
        osc.start(now);
        osc.stop(now + 0.14);
      } else if (kind === 'hug') {
        osc.type = 'sine';
        osc.frequency.setValueAtTime(392, now);
        osc.frequency.exponentialRampToValueAtTime(523, now + 0.14);
        gain.gain.setValueAtTime(0.001, now);
        gain.gain.linearRampToValueAtTime(0.055, now + 0.025);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.22);
        osc.start(now);
        osc.stop(now + 0.23);
      }
    } catch (e) {}
  }

  function dismissBubble(rec) {
    if (!rec || rec.gone) return;
    rec.gone = true;
    clearTimeout(rec.timer);
    if (rec.el) rec.el.classList.add('is-fading');
    setTimeout(function () {
      if (rec.el && rec.el.parentNode) rec.el.parentNode.removeChild(rec.el);
      activeBubbles = activeBubbles.filter(function (b) { return b !== rec; });
    }, 340);
  }

  /**
   * Spawn a comic pop-up bubble right beside the character (auto-avoiding center face),
   * alternating sides or following touch side so multiple taps feel lively like real banter.
   */
  function showBubble(text, durationMs, opts) {
    var companion = document.querySelector('#companion-page .companion');
    if (!companion || !text) return;
    var rect = companion.getBoundingClientRect();
    var w = rect.width || 420;
    var h = rect.height || 370;

    // Limit to 3 concurrent floating bubbles
    while (activeBubbles.length >= 3) {
      dismissBubble(activeBubbles.shift());
    }

    // Choose left or right flank of the character (keeps center face 100% unobstructed)
    var side;
    if (opts && (opts.side === 'left' || opts.side === 'right')) {
      side = opts.side;
      nextBubbleSide = side === 'left' ? 'right' : 'left';
    } else if (opts && typeof opts.x === 'number' && w > 0) {
      // Tap on left half -> spawn on left side; tap on right half -> right side (flip if crowded)
      var preferred = opts.x < w * 0.5 ? 'left' : 'right';
      var sameSideCount = activeBubbles.filter(function (b) { return b.side === preferred; }).length;
      side = sameSideCount >= 2 ? (preferred === 'left' ? 'right' : 'left') : preferred;
      nextBubbleSide = side === 'left' ? 'right' : 'left';
    } else {
      side = nextBubbleSide;
      nextBubbleSide = side === 'left' ? 'right' : 'left';
    }

    // In desk mode left side holds clock (top) + focus card (bottom), so prefer right side if left is tight
    if (deskMode && side === 'left') {
      var rightCount = activeBubbles.filter(function (b) { return b.side === 'right'; }).length;
      if (rightCount < 2) side = 'right';
    }

    // Pick a vertical slot near tap Y (or upper shoulder zone) avoiding overlap with existing bubbles on same side
    var minTop = deskMode ? 54 : 52;
    var maxTop = Math.max(minTop + 40, h - 108);
    var desiredTop = (opts && typeof opts.y === 'number')
      ? Math.max(minTop, Math.min(maxTop, opts.y - 26))
      : Math.round(minTop + (maxTop - minTop) * (0.22 + Math.random() * 0.35));

    var sameSide = activeBubbles.filter(function (b) { return b.side === side; });
    for (var attempt = 0; attempt < 5; attempt++) {
      var clash = false;
      for (var i = 0; i < sameSide.length; i++) {
        if (Math.abs(sameSide[i].top - desiredTop) < 50) {
          clash = true;
          break;
        }
      }
      if (!clash) break;
      desiredTop = desiredTop + 54;
      if (desiredTop > maxTop) desiredTop = minTop + ((desiredTop - minTop) % Math.max(1, maxTop - minTop));
    }

    var el = document.createElement('div');
    el.className = 'lx-pop-bubble side-' + side;
    el.setAttribute('role', 'status');
    el.textContent = text;
    el.style.top = Math.round(desiredTop) + 'px';

    // Hug the character's flank tightly while keeping center 34%..66% face area clear
    var flankInset = deskMode ? Math.round(Math.max(14, w * 0.08)) : 8;
    if (side === 'left') {
      el.style.left = flankInset + 'px';
      el.style.right = 'auto';
    } else {
      el.style.right = flankInset + 'px';
      el.style.left = 'auto';
    }

    companion.appendChild(el);
    var rec = { el: el, side: side, top: desiredTop, gone: false, timer: 0 };
    activeBubbles.push(rec);
    rec.timer = setTimeout(function () { dismissBubble(rec); }, durationMs || 3100);
    return rec;
  }

  function spawnParticle(stage, x, y, symbol) {
    if(quiet())return;
    if (!stage) return;
    var el = document.createElement('span');
    el.className = 'lx-touch-particle';
    el.textContent = symbol || '✦';
    el.style.left = x + 'px';
    el.style.top = y + 'px';
    stage.appendChild(el);
    setTimeout(function () {
      if (el.parentNode) el.parentNode.removeChild(el);
    }, 950);
  }

  function isStageInteractiveTarget(target) {
    if (!target || !target.closest) return true;
    return !target.closest('button, a, input, select, textarea, dialog, .stage-toolbar, .lx-stage-pill-bar, .lx-desk-clock-card, .lx-focus-card, .lx-desk-actions');
  }

  function wakeFromDrowsy() {
    if (!drowsy) return;
    drowsy = false;
    if (window.lingxiAvatar && window.lingxiAvatar.setDrowsy) {
      window.lingxiAvatar.setDrowsy(false);
    }
    updatePresenceUi();
  }

  function bindStageTouch(stage) {
    if (!stage || stage.dataset.lxTouchBound === '1') return;
    stage.dataset.lxTouchBound = '1';

    var downX = 0, downY = 0, downAt = 0, movedDist = 0, patTriggered = false, holdTimer = 0, tracking = false;

    stage.addEventListener('pointerdown', function (e) {
      if (!isStageInteractiveTarget(e.target)) return;
      if (document.body.classList.contains('call-immersive')) return;
      if(Date.now()<restUntil)return;
      if(quiet()){
        window.lingxiAvatar?.roomAction?.('lean');
        return;
      }
      tracking = true;
      downX = e.clientX;
      downY = e.clientY;
      downAt = Date.now();
      movedDist = 0;
      patTriggered = false;
      wakeFromDrowsy();

      var rect = stage.getBoundingClientRect();
      var relY = (downY - rect.top) / Math.max(1, rect.height);
      clearTimeout(holdTimer);
      holdTimer = setTimeout(function () {
        if (!tracking || movedDist > 18 || quiet() || document.hidden || document.body.classList.contains('call-immersive')) return;
        tracking = false;
        var lines = ROLE_LINES[roleId()];
        window.lingxiRoom?.touch();
        haptic('heartbeat');
        playSfx('hug');
        if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('hug', { duration: 1200 });
        setTempExpression('TsunShy', 3000);
        spawnParticle(stage, downX - rect.left, downY - rect.top, '♡');
        showBubble(pick(lines.hug), 3400, { x: downX - rect.left, y: downY - rect.top });
      }, 540);

      if (relY < 0.42) stage.dataset.lxZone = 'head';
      else if (relY < 0.65) stage.dataset.lxZone = 'cheek';
      else stage.dataset.lxZone = 'body';
    }, { passive: true });

    stage.addEventListener('pointermove', function (e) {
      if (!tracking) return;
      var dx = e.clientX - downX;
      var dy = e.clientY - downY;
      movedDist = Math.max(movedDist, Math.hypot(dx, dy));
      if (movedDist > 16) clearTimeout(holdTimer);

      if (!patTriggered && stage.dataset.lxZone === 'head' && Math.abs(dx) > 24 && Math.abs(dy) < 42) {
        patTriggered = true;
        tracking = false;
        clearTimeout(holdTimer);
        var rect = stage.getBoundingClientRect();
        triggerHeadPat(stage, e.clientX - rect.left, e.clientY - rect.top);
      }
    }, { passive: true });

    function onRelease(e) {
      clearTimeout(holdTimer);
      if (!tracking) return;
      tracking = false;
      var dt = Date.now() - downAt;
      if (movedDist > 22 || dt > 520) return;

      var rect = stage.getBoundingClientRect();
      var lx = e.clientX - rect.left;
      var ly = e.clientY - rect.top;
      var zone = stage.dataset.lxZone || 'cheek';
      var lines = ROLE_LINES[roleId()];

      if (zone === 'head') {
        triggerHeadPat(stage, lx, ly);
      } else if (zone === 'cheek') {
        var now = Date.now();
        if (now - lastPokeAt < 3200) pokeCount++;
        else pokeCount = 1;
        lastPokeAt = now;
        var dir = lx < rect.width * 0.5 ? 1 : -1;
        haptic('poke');
        if (pokeCount >= 3) {
          pokeCount = 0;
          restUntil=now+5500;
          playSfx('angry');
          if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('pokeAngry', { duration: 850, dir: dir });
          setTempExpression('Angry', 2800);
          spawnParticle(stage, lx, ly, '💢');
          showBubble(lines.pokeAngry[Math.floor(Math.random()*lines.pokeAngry.length)], 3300, { x: lx, y: ly });
        } else {
          playSfx('poke');
          if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('poke', { duration: 750, dir: dir });
          setTempExpression('Blushed', 2200);
          spawnParticle(stage, lx, ly, '✧');
          showBubble(pick(lines.poke), 2900, { x: lx, y: ly });
        }
      } else {
        haptic('tap');
        playSfx('pat');
        if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('pat', { duration: 750 });
        setTempExpression('StarryEye', 2200);
        spawnParticle(stage, lx, ly, '✦');
        showBubble(pick(lines.pat), 2900, { x: lx, y: ly });
      }
    }

    stage.addEventListener('pointerup', onRelease, { passive: true });
    stage.addEventListener('pointercancel', function () {
      tracking = false;
      clearTimeout(holdTimer);
    }, { passive: true });
  }

  function triggerHeadPat(stage, x, y) {
    var lines = ROLE_LINES[roleId()];
    var known=window.lingxiRoom?.touch();
    haptic('pat');
    playSfx('pat');
    if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('pat', { duration: 1050 });
    setTempExpression('Blushed', 2800);
    spawnParticle(stage, x, y, '♡');
    setTimeout(function () { spawnParticle(stage, x + 18, y - 10, '✦'); }, 120);
    showBubble(pick(known?[window.lingxiRoom.patLine()]:lines.pat), 3100, { x: x, y: y });
  }

  function formatVisionSummary(data) {
    if (!data || !data.ok) return '';
    var items = Array.isArray(data.items) ? data.items : [];
    if (!items.length) return '当前镜头画面中未检测到明显的日常物品。';
    var names = [];
    for (var i = 0; i < items.length && i < 6; i++) {
      var label = items[i].zh || items[i].label || '';
      var pct = Math.round((items[i].score || 0) * 100);
      if (label) names.push(label + '(' + pct + '%)');
    }
    var srcLabel = data.source === 'front' ? '前置镜头' : (data.source === 'external' ? '外接镜头' : '后置镜头');
    return srcLabel + '识别到：' + names.join('、');
  }

  function captureVisionOnceAsync(timeoutMs) {
    return new Promise(function (resolve) {
      if (!window.LingxiAndroid || typeof LingxiAndroid.visionCaptureOnce !== 'function') {
        resolve(null);
        return;
      }
      var settled = false;
      var timer = setTimeout(function () {
        if (!settled) {
          settled = true;
          pendingVisionResolve = null;
          resolve(null);
        }
      }, timeoutMs || 3600);

      pendingVisionResolve = function (data) {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        pendingVisionResolve = null;
        resolve(data || null);
      };

      try {
        var cfg = {};
        if (typeof LingxiAndroid.visionConfig === 'function') {
          cfg = JSON.parse(LingxiAndroid.visionConfig() || '{}');
        }
        LingxiAndroid.visionCaptureOnce(cfg.source || 'back', cfg.externalUrl || '');
      } catch (e) {
        if (!settled) {
          settled = true;
          clearTimeout(timer);
          pendingVisionResolve = null;
          resolve(null);
        }
      }
    });
  }

  window.addEventListener('lingxi-vision-once', function (e) {
    var data = e.detail || {};
    if (data && data.ok) lastVisionCache = data;
    if (typeof pendingVisionResolve === 'function') pendingVisionResolve(data);
  });

  window.addEventListener('lingxi-vision-result', function (e) {
    var data = e.detail || {};
    if (data && data.ok) lastVisionCache = data;
  });

  async function prepareVisionForChat(userText, onProgress, abortSignal) {
    var now = Date.now();
    var cached = lastVisionCache;
    if (!cached && window.LingxiAndroid && typeof LingxiAndroid.visionLastResult === 'function') {
      try {
        var raw = JSON.parse(LingxiAndroid.visionLastResult() || '{}');
        if (raw && raw.ok) cached = raw;
      } catch (e) {}
    }
    var cacheFresh = cached && cached.ok && cached.capturedAt && (now - cached.capturedAt < 45000);
    var wantsLook = VISION_INTENT_RE.test(String(userText || ''));

    if (!wantsLook) {
      return cacheFresh ? formatVisionSummary(cached) : '';
    }

    if (cacheFresh && now - cached.capturedAt < 8000) {
      var reused = formatVisionSummary(cached);
      if (reused) showBubble('刚刚看到：' + (cached.summary || reused), 3000);
      return reused;
    }

    if (typeof onProgress === 'function') onProgress('正在探头看一眼…');
    showBubble('让我探头看一眼哦…', 2200);
    setTempExpression('StarryEye', 2400);

    var captured = await captureVisionOnceAsync(3600);
    if (abortSignal && abortSignal.aborted) return '';
    if (captured && captured.ok) {
      var summary = formatVisionSummary(captured);
      if (captured.items && captured.items.length) {
        showBubble('我看到了：' + (captured.summary || summary), 3200);
      } else {
        showBubble('看了一眼，好像没认出明显的物品呢…', 2800);
      }
      return summary;
    }
    return cacheFresh ? formatVisionSummary(cached) : '';
  }

  async function quickLookAndChat() {
    haptic('tap');
    exitDeskMode();
    if (window.lingxiUi) window.lingxiUi.navigate('companion');
    var msg = document.getElementById('message');
    if (!msg) return;
    msg.value = '帮我看看镜头前面有什么，和我聊聊吧！';
    msg.dispatchEvent(new Event('input', { bubbles: true }));
    var form = document.getElementById('chat-form');
    if (form && typeof form.requestSubmit === 'function') form.requestSubmit();
  }

  var pillClockEl = null;
  var pillFocusBtn = null;
  var deskTimeEl = null;
  var deskDateEl = null;
  var deskPresenceEl = null;
  var focusTimerEl = null;
  var focusBarFillEl = null;
  var focusStartBtn = null;
  var deskFaceBtn = null;

  function pad2(n) { return n < 10 ? '0' + n : String(n); }

  function formatMmSs(sec) {
    var s = Math.max(0, Math.floor(sec));
    return pad2(Math.floor(s / 60)) + ':' + pad2(s % 60);
  }

  function updateClockUi() {
    var d = new Date();
    var hhmm = pad2(d.getHours()) + ':' + pad2(d.getMinutes());
    var weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
    var dateText = (d.getMonth() + 1) + '月' + d.getDate() + '日 · ' + weekdays[d.getDay()];

    var batStr = '';
    try {
      if (window.LingxiAndroid && typeof LingxiAndroid.battery === 'function') {
        var b = JSON.parse(LingxiAndroid.battery() || '{}');
        if (typeof b.level === 'number' && b.level >= 0) {
          batStr = ' · ' + (b.charging ? '⚡' : '🔋') + b.level + '%';
        }
      }
    } catch (e) {}

    if (pillClockEl) {
      pillClockEl.textContent = focusRunning ? ('专注 ' + formatMmSs(focusRemainingSec)) : (hhmm + ' · 桌搭');
    }
    if (pillFocusBtn) {
      pillFocusBtn.classList.toggle('is-focusing', focusRunning);
    }
    if (deskTimeEl) deskTimeEl.textContent = hhmm;
    if (deskDateEl) deskDateEl.textContent = dateText + batStr;
  }

  function updatePresenceUi() {
    if (!deskPresenceEl) return;
    var textNode = deskPresenceEl.querySelector('span:last-child');
    var label = focusRunning
      ? '专注陪伴中 · 免打扰'
      : drowsy
        ? '你不在桌边 · 轻歇中'
        : facePresent
          ? '正在看着你'
          : '桌搭待机 · 轻触角色互动';
    if (textNode) textNode.textContent = label;
    deskPresenceEl.classList.toggle('is-drowsy', drowsy);
  }

  function updateFocusUi() {
    if (focusTimerEl) focusTimerEl.textContent = formatMmSs(focusRemainingSec);
    if (focusBarFillEl) {
      var pct = focusDurationSec > 0 ? Math.min(100, Math.max(0, (1 - focusRemainingSec / focusDurationSec) * 100)) : 0;
      focusBarFillEl.style.width = pct.toFixed(1) + '%';
    }
    if (focusStartBtn) {
      focusStartBtn.textContent = focusRunning ? '暂停' : (focusRemainingSec < focusDurationSec ? '继续' : '开始专注');
    }
    updateClockUi();
    updatePresenceUi();
  }

  function setFocusMinutes(mins) {
    focusRunning = false;
    focusDurationSec = mins * 60;
    focusRemainingSec = focusDurationSec;
    haptic('tap');
    updateFocusUi();
    if (deskMode) showBubble('已选 ' + mins + ' 分钟', 1800);
  }

  function toggleFocusRun() {
    haptic('tap');
    if (focusRunning) {
      focusRunning = false;
      focusRemainingSec = Math.max(0, Math.ceil((focusEndAt - Date.now()) / 1000));
      updateFocusUi();
      showBubble('先暂停一下，等你准备好再继续。', 2400);
    } else {
      if (focusRemainingSec <= 0) focusRemainingSec = focusDurationSec;
      window.lingxiRoom?.close();
      focusRunning = true;
      focusEndAt = Date.now() + focusRemainingSec * 1000;
      wakeFromDrowsy();
      updateFocusUi();
      showBubble(roleId()==='oliya'?'开始吧。我不打扰你。':roleId()==='tororo'?'喵。':'你先忙，我在这儿。', 2600);
    }
  }

  function resetFocus() {
    haptic('tap');
    focusRunning = false;
    focusRemainingSec = focusDurationSec;
    updateFocusUi();
  }

  function enterDeskMode(silent) {
    if (document.body.classList.contains('call-immersive')) return;
    if (window.lingxiIme && window.lingxiIme.close) window.lingxiIme.close();
    window.lingxiRoom?.close();
    deskMode = true;
    document.body.classList.add('lx-desk-mode');
    if (silent !== true) haptic('tap');
    updateClockUi();
    updateFocusUi();
    updateDeskFaceBtn();
    setTimeout(function () {
      if (window.lingxiAvatar && window.lingxiAvatar.refit) window.lingxiAvatar.refit();
    }, 60);
  }

  function exitDeskMode() {
    if (!deskMode) return;
    window.lingxiRoom?.close();
    deskMode = false;
    document.body.classList.remove('lx-desk-mode');
    setTimeout(function () {
      if (window.lingxiAvatar && window.lingxiAvatar.refit) window.lingxiAvatar.refit();
    }, 60);
  }

  function updateDeskFaceBtn() {
    if (!deskFaceBtn) return;
    var on = !!(window.lingxiHandTracking && window.lingxiHandTracking.isRunning && window.lingxiHandTracking.isRunning());
    deskFaceBtn.classList.toggle('is-on', on);
    deskFaceBtn.textContent = on ? '跟随：开' : '跟随：关';
  }

  function buildStageUI() {
    var companion = document.querySelector('#companion-page .companion');
    var stage = document.getElementById('character');
    if (!companion || !stage) return;

    if (!companion.querySelector('.lx-stage-pill-bar')) {
      var pillBar = document.createElement('div');
      pillBar.className = 'lx-stage-pill-bar';

      pillFocusBtn = document.createElement('button');
      pillFocusBtn.type = 'button';
      pillFocusBtn.className = 'lx-stage-pill';
      pillFocusBtn.title = '切换全屏桌搭待机与番茄专注模式';
      pillFocusBtn.innerHTML = '<span class="lx-pill-dot"></span><span id="lx-pill-clock">--:-- · 桌搭</span>';
      pillFocusBtn.onclick = enterDeskMode;
      pillClockEl = pillFocusBtn.querySelector('#lx-pill-clock');

      var eyeSvg = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>';
      var quickLookBtn = document.createElement('button');
      quickLookBtn.type = 'button';
      quickLookBtn.className = 'lx-stage-pill';
      quickLookBtn.title = '快速看一眼镜头前的物品并直接开聊';
      quickLookBtn.innerHTML = eyeSvg + '<span>看一眼</span>';
      quickLookBtn.onclick = quickLookAndChat;

      pillBar.appendChild(pillFocusBtn);
      pillBar.appendChild(quickLookBtn);
      companion.appendChild(pillBar);
    }

    if (!companion.querySelector('.lx-desk-hud')) {
      var hud = document.createElement('div');
      hud.className = 'lx-desk-hud';
      hud.innerHTML =
        '<div class="lx-desk-clock-card">' +
          '<div class="lx-desk-time" id="lx-desk-time">--:--</div>' +
          '<div class="lx-desk-date" id="lx-desk-date">--</div>' +
          '<div class="lx-desk-presence" id="lx-desk-presence"><span class="lx-desk-presence-dot"></span><span>桌搭待机 · 轻触角色互动</span></div>' +
        '</div>' +
        '<div class="lx-focus-card">' +
          '<div class="lx-focus-head">' +
            '<span class="lx-focus-title">番茄专注陪伴</span>' +
            '<span class="lx-focus-timer" id="lx-focus-timer">25:00</span>' +
          '</div>' +
          '<div class="lx-focus-bar"><div class="lx-focus-bar-fill" id="lx-focus-bar-fill"></div></div>' +
          '<div class="lx-focus-row">' +
            '<button type="button" class="lx-focus-btn is-primary" id="lx-focus-start">开始专注</button>' +
            '<button type="button" class="lx-focus-btn" data-fmin="15">15m</button>' +
            '<button type="button" class="lx-focus-btn is-active" data-fmin="25">25m</button>' +
            '<button type="button" class="lx-focus-btn" data-fmin="45">45m</button>' +
            '<button type="button" class="lx-focus-btn" id="lx-focus-reset" title="重置">↺</button>' +
          '</div>' +
        '</div>' +
        '<div class="lx-desk-actions">' +
          '<button type="button" class="lx-desk-action" id="lx-desk-face">跟随：关</button>' +
          '<button type="button" class="lx-desk-action" id="lx-desk-look"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg><span>看一眼</span></button>' +
          '<button type="button" class="lx-desk-action" id="lx-desk-call"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 3H4a1 1 0 0 0-1 1c0 9.4 7.6 17 17 17a1 1 0 0 0 1-1v-4l-5-2-2 2a13 13 0 0 1-6-6l2-2Z"/></svg><span>通话</span></button>' +
          '<button type="button" class="lx-desk-action is-accent" id="lx-desk-chat">聊两句 ↗</button>' +
        '</div>' +
        '<div class="lx-desk-tip">摸摸头 · 长按拥抱 · 在角色下半身左右划动打招呼</div>';
      companion.appendChild(hud);

      deskTimeEl = hud.querySelector('#lx-desk-time');
      deskDateEl = hud.querySelector('#lx-desk-date');
      deskPresenceEl = hud.querySelector('#lx-desk-presence');
      focusTimerEl = hud.querySelector('#lx-focus-timer');
      focusBarFillEl = hud.querySelector('#lx-focus-bar-fill');
      focusStartBtn = hud.querySelector('#lx-focus-start');
      deskFaceBtn = hud.querySelector('#lx-desk-face');

      focusStartBtn.onclick = toggleFocusRun;
      hud.querySelector('#lx-focus-reset').onclick = resetFocus;
      hud.querySelectorAll('[data-fmin]').forEach(function (btn) {
        btn.onclick = function () {
          hud.querySelectorAll('[data-fmin]').forEach(function (b) { b.classList.remove('is-active'); });
          btn.classList.add('is-active');
          setFocusMinutes(Number(btn.dataset.fmin) || 25);
        };
      });

      deskFaceBtn.onclick = function () {
        haptic('tap');
        if (window.lingxiHandTracking && window.lingxiHandTracking.toggle) {
          window.lingxiHandTracking.toggle();
          setTimeout(updateDeskFaceBtn, 160);
        }
      };
      hud.querySelector('#lx-desk-look').onclick = quickLookAndChat;
      hud.querySelector('#lx-desk-call').onclick = function () {
        haptic('tap');
        exitDeskMode();
        var openCall = document.getElementById('open-call');
        if (openCall) openCall.click();
      };
      hud.querySelector('#lx-desk-chat').onclick = function () {
        haptic('tap');
        exitDeskMode();
      };
    }

    bindStageTouch(stage);
    updateClockUi();
    updateFocusUi();
  }

  window.addEventListener('lingxi-device-motion', function (e) {
    var d = e.detail || {};
    var stage = document.getElementById('character');
    var lines = ROLE_LINES[roleId()];
    if (d.kind === 'shake') {
      if (document.body.classList.contains('call-immersive')) return;
      wakeFromDrowsy();
      haptic('poke');
      if (window.lingxiAvatar && window.lingxiAvatar.pulse) window.lingxiAvatar.pulse('shake', { duration: 1150 });
      setTempExpression('Angry', 2600);
      if (stage) {
        var r = stage.getBoundingClientRect();
        spawnParticle(stage, r.width * 0.5, r.height * 0.3, '💫');
      }
      showBubble(pick(lines.shake), 3200);
    } else if (d.kind === 'posture') {
      if (d.faceDown) {
        try { if (window.lingxiSpeech && window.lingxiSpeech.stop) window.lingxiSpeech.stop(); } catch (err) {}
        try { if (window.LingxiAndroid && LingxiAndroid.stopSpeech) LingxiAndroid.stopSpeech(); } catch (err) {}
        drowsy = true;
        if (window.lingxiAvatar && window.lingxiAvatar.setDrowsy) window.lingxiAvatar.setDrowsy(true);
        updatePresenceUi();
      } else {
        wakeFromDrowsy();
        showBubble('嗯？翻回来了呀。', 2200);
      }
    }
  });

  window.addEventListener('lingxi-face-track', function (e) {
    var d = e.detail || {};
    setTimeout(updateDeskFaceBtn, 50);
    if (d.state === 'running' && d.present) {
      var now = Date.now();
      var awayMs = now - lastFaceSeenAt;
      lastFaceSeenAt = now;
      if (!facePresent) {
        facePresent = true;
        if (continuousSitStart === 0) continuousSitStart = now;
      }
      wakeFromDrowsy();

      if (d.justArrived && awayMs > 10 * 60 * 1000 && !quiet() && !document.body.classList.contains('call-immersive')) {
        window.lingxiRoom?.greeted();
        var hr = new Date().getHours();
        var lines = ROLE_LINES[roleId()];
        var greet = hr >= 5 && hr < 11 ? lines.returnMorning : (hr >= 22 || hr < 5 ? lines.returnNight : lines.returnDay);
        setTempExpression('StarryEye', 2600);
        showBubble(greet, 4000);
      }
      updatePresenceUi();
    } else if (d.state === 'waiting' || d.state === 'off') {
      facePresent = false;
      if (d.state === 'off') continuousSitStart = 0;
      updatePresenceUi();
    }
  });

  var thinkingBubbleRec = null;
  function clearThinkingBubble() {
    if (thinkingBubbleRec) {
      dismissBubble(thinkingBubbleRec);
      thinkingBubbleRec = null;
    }
  }
  window.addEventListener('lingxi-thinking', function () {
    wakeFromDrowsy();
    clearThinkingBubble();
    var waitLine = (window.lingxiCharacter && window.lingxiCharacter.waiting) || '正在思考…';
    if(!quiet()) thinkingBubbleRec = showBubble(waitLine, 2600);
  });
  window.addEventListener('lingxi-thinking-end', clearThinkingBubble);
  window.addEventListener('lingxi-reply', clearThinkingBubble);

  window.addEventListener('lingxi-ui-page', function (e) {
    if (e.detail && e.detail.page !== 'companion') exitDeskMode();
  });
  window.addEventListener('lingxi-ime-change', function (e) {
    if (e.detail && e.detail.open) exitDeskMode();
  });
  window.addEventListener('lingxi-auth-locked', function () {
    exitDeskMode();
    focusRunning = false;
  });

  var lastClockTick = 0;
  var lastClockMinute = -1;
  var heartbeatTimer = 0;

  function heartbeatTick() {
    window.lingxiRoom?.tick();
    var now = Date.now();
    if (focusRunning) {
      var left = Math.ceil((focusEndAt - now) / 1000);
      if (left <= 0) {
        focusRunning = false;
        focusRemainingSec = 0;
        updateFocusUi();
        haptic('alert');
        setTempExpression('StarryEye', 4500);
        var doneMsg = ROLE_LINES[roleId()].focusDone;
        showBubble(doneMsg, 6000);
        if (typeof window.toast === 'function') window.toast('番茄专注完成！起来活动一下吧～');
        try {
          if (window.lingxiSpeech && window.lingxiSpeech.speak && !document.body.classList.contains('call-immersive')) {
            window.lingxiSpeech.speak(doneMsg, false, 'reminder');
          }
        } catch (e) {}
      } else if (left !== focusRemainingSec) {
        focusRemainingSec = left;
        updateFocusUi();
      }
    }

    var trackOn = !!(window.lingxiHandTracking && window.lingxiHandTracking.isRunning && window.lingxiHandTracking.isRunning());
    if (trackOn && !facePresent && !drowsy && now - lastFaceSeenAt > 3 * 60 * 1000 && !document.body.classList.contains('call-immersive')) {
      drowsy = true;
      continuousSitStart = 0;
      if (window.lingxiAvatar && window.lingxiAvatar.setDrowsy) window.lingxiAvatar.setDrowsy(true);
      updatePresenceUi();
    }

    if (trackOn && facePresent && !quiet() && !document.body.classList.contains('call-immersive') && continuousSitStart > 0 && now - continuousSitStart > 60 * 60 * 1000 && now - lastSedentaryTipAt > 60 * 60 * 1000) {
      lastSedentaryTipAt = now;
      showBubble(ROLE_LINES[roleId()].sedentary, 5000);
    }

    var curMinute = Math.floor(now / 60000);
    if (curMinute !== lastClockMinute || now - lastClockTick >= 15000) {
      lastClockMinute = curMinute;
      lastClockTick = now;
      updateClockUi();
    }
  }

  function startHeartbeat() {
    if (document.hidden) return;
    heartbeatTick();
    if (!heartbeatTimer) heartbeatTimer = setInterval(heartbeatTick, 1000);
  }

  function stopHeartbeat() {
    if (heartbeatTimer) {
      clearInterval(heartbeatTimer);
      heartbeatTimer = 0;
    }
  }

  document.addEventListener('visibilitychange', function () {
    if (document.hidden) stopHeartbeat();
    else startHeartbeat();
  });
  window.addEventListener('lingxi-device-resume', startHeartbeat);
  startHeartbeat();

  window.lingxiInteraction = {
    enterDeskMode: enterDeskMode,
    exitDeskMode: exitDeskMode,
    isDeskMode: function () { return deskMode; },
    isQuiet: quiet,
    isFocusing: function(){return focusRunning;},
    isResting: function(){return drowsy;},
    showBubble: showBubble,
    haptic: haptic,
    quickLookAndChat: quickLookAndChat,
    prepareVisionForChat: prepareVisionForChat
  };

  function boot() {
    if (!document.getElementById('character')) {
      setTimeout(boot, 250);
      return;
    }
    buildStageUI();
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
