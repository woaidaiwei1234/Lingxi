(function () {
  'use strict';

  async function request(route, payload) {
    const response = await fetch('/api/' + route, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload || {})
    });
    const data = await response.json();
    if (!response.ok) throw Error(data.error || '请求未完成，请重试。');
    return data;
  }

  function mount(page) {
    page.innerHTML = `
      <div class="lx-page-heading">
        <h1>物联</h1><span class="lx-status-chip" data-ha="status">未连接</span>
      </div>
      <section class="lx-registry lx-ha-connection">
        <div class="lx-ha-toolbar">
          <div><h2>米家连接</h2><small data-ha="connection">通过 Home Assistant 导入米家设备</small></div>
          <button type="button" class="lx-link-button" data-ha="edit" aria-expanded="false" aria-controls="lx-ha-form">连接中枢</button>
        </div>
        <form id="lx-ha-form" data-ha="form" class="lx-ha-form" hidden autocomplete="off">
          <p>在 Home Assistant 添加 Xiaomi Home，授权后选择米家里的家庭和设备。</p>
          <label>中枢地址<input data-ha="address" type="text" inputmode="url" placeholder="https://你的中枢域名" maxlength="256" required autocapitalize="off" spellcheck="false"></label>
          <label>长期访问令牌<input data-ha="token" type="password" maxlength="4096" required autocomplete="off" spellcheck="false"></label>
          <div class="lx-ha-actions">
            <button type="submit" data-ha="save">连接并同步</button>
            <button type="button" class="lx-link-button" data-ha="remove" hidden>断开连接</button>
          </div>
        </form>
      </section>
      <div class="lx-section-heading">
        <h2>家庭设备</h2><button type="button" class="lx-link-button" data-ha="refresh" disabled>刷新</button>
      </div>
      <p data-ha="message" class="lx-inline-result" role="status">连接中枢后会显示灯、开关和温湿度。</p>
      <div data-ha="devices" class="lx-device-grid"></div>
      <details class="lx-ha-legacy" data-ha="legacy">
        <summary>原有网关设备</summary>
        <div data-ha="legacy-list" class="lx-registry"></div>
      </details>`;

    const ui = name => page.querySelector('[data-ha="' + name + '"]');
    const types = { light: '灯', switch: '开关', temperature: '温度', humidity: '湿度' };
    const symbols = { light: '☼', switch: '电', temperature: '°', humidity: '%' };
    const devices = new Map();
    let configured = false;
    let online = false;
    let busy = false;
    let savedAddress = '';

    function controls() {
      ui('refresh').disabled = busy || !configured;
      ui('save').disabled = busy;
      ui('remove').disabled = busy;
      ui('remove').hidden = !configured;
      ui('edit').disabled = busy;
      ui('devices').querySelectorAll('button').forEach(button => {
        button.disabled = busy || !online || button.dataset.available !== 'true';
      });
    }

    async function run(task, recover) {
      if (busy) return;
      busy = true;
      controls();
      try {
        await task();
      } catch (error) {
        if (recover) recover();
        ui('message').textContent = error.message || '连接失败，请重试。';
      } finally {
        busy = false;
        controls();
      }
    }

    function render() {
      const list = Array.from(devices.values());
      list.sort((a, b) => a.name.localeCompare(b.name, 'zh-CN') || a.entityId.localeCompare(b.entityId));
      ui('devices').replaceChildren();
      list.forEach(device => {
        const card = document.createElement('article');
        card.className = 'lx-device-card lx-ha-card';
        const top = document.createElement('div');
        top.className = 'lx-device-top';
        const icon = document.createElement('span');
        icon.className = 'lx-device-icon';
        icon.setAttribute('aria-hidden', 'true');
        icon.textContent = symbols[device.kind];
        const category = document.createElement('span');
        category.className = 'lx-tag';
        category.textContent = types[device.kind];
        top.append(icon, category);
        const name = document.createElement('h3');
        name.textContent = device.name;
        const bottom = document.createElement('div');
        bottom.className = 'lx-device-bottom';
        const status = document.createElement('span');
        const power = device.kind === 'light' || device.kind === 'switch';
        const on = device.state === 'on';
        status.textContent = !device.available ? (device.state === 'unavailable' ? '设备不可用' : '状态未知')
          : power ? (on ? '已开启' : '已关闭') : device.state + (device.unit ? ' ' + device.unit : '');
        bottom.append(status);
        if (power) {
          const toggle = document.createElement('button');
          toggle.className = 'lx-switch';
          toggle.type = 'button';
          toggle.setAttribute('role', 'switch');
          toggle.setAttribute('aria-label', device.name);
          if (device.available) toggle.setAttribute('aria-checked', String(on));
          else toggle.setAttribute('aria-checked', 'false');
          toggle.dataset.available = String(device.available);
          toggle.append(document.createElement('span'));
          toggle.addEventListener('click', () => setPower(device, on ? 'off' : 'on'));
          bottom.append(toggle);
        }
        card.append(top, name, bottom);
        ui('devices').append(card);
      });
      controls();
    }

    function applyOverview(data) {
      configured = data.configured;
      online = configured && !data.error;
      savedAddress = data.address || '';
      ui('connection').textContent = savedAddress || '通过 Home Assistant 导入米家设备';
      ui('edit').textContent = configured ? '连接设置' : '连接中枢';
      ui('status').textContent = online ? '中枢已连接' : configured ? '中枢不可用' : '未连接';
      ui('status').dataset.state = online ? 'online' : 'offline';
      devices.clear();
      data.devices.forEach(device => devices.set(device.entityId, device));
      render();
      ui('message').textContent = data.error || (devices.size ? '' :
        configured ? '中枢已连接。请在 Home Assistant 导入灯、开关或温湿度。' : '连接中枢后会显示灯、开关和温湿度。');
    }

    function refresh() {
      return run(async () => {
        ui('message').textContent = '正在读取设备状态…';
        applyOverview(await request('iot-ha-overview'));
      }, () => {
        online = false;
        ui('status').textContent = '中枢不可用';
        ui('status').dataset.state = 'offline';
        devices.clear();
        render();
      });
    }

    function setPower(device, state) {
      return run(async () => {
        ui('message').textContent = '正在确认「' + device.name + '」状态…';
        const outcome = await request('iot-ha-power', { entityId: device.entityId, state });
        devices.set(device.entityId, outcome.device || { ...device, available: false });
        render();
        ui('message').textContent = outcome.confirmed
          ? '「' + device.name + '」' + (state === 'on' ? '已开启。' : '已关闭。')
          : '暂未确认「' + device.name + '」是否完成，请刷新状态。';
      }, () => {
        devices.set(device.entityId, { ...device, available: false });
        render();
      });
    }

    ui('edit').addEventListener('click', () => {
      const form = ui('form');
      form.hidden = !form.hidden;
      ui('address').value = savedAddress;
      ui('token').value = '';
      ui('edit').setAttribute('aria-expanded', String(!form.hidden));
      if (!form.hidden) (savedAddress ? ui('token') : ui('address')).focus();
    });
    ui('form').addEventListener('submit', event => {
      event.preventDefault();
      run(async () => {
        const payload = { address: ui('address').value.trim(), token: ui('token').value.trim() };
        ui('token').value = '';
        ui('message').textContent = '正在连接 Home Assistant…';
        applyOverview(await request('iot-ha-connect', payload));
        ui('form').hidden = true;
        ui('edit').setAttribute('aria-expanded', 'false');
      });
    });
    ui('remove').addEventListener('click', () => run(async () => {
      applyOverview(await request('iot-ha-disconnect'));
      ui('form').hidden = true;
      ui('token').value = '';
      ui('edit').setAttribute('aria-expanded', 'false');
    }));
    ui('refresh').addEventListener('click', refresh);

    ui('legacy').addEventListener('toggle', async () => {
      const list = ui('legacy-list');
      if (!ui('legacy').open) return;
      list.textContent = '正在读取…';
      try {
        const data = await request('iot-overview');
        list.textContent = data.connected ? '暂无已登记设备。' : '原有网关暂未连接。';
        if (!data.connected || !data.devices.length) return;
        list.replaceChildren();
        data.devices.forEach(device => {
          const row = document.createElement('div');
          row.className = 'lx-registry-item';
          row.textContent = (device.name || device.id) + ' · ' + (device.room || '未分房间')
            + (device.adapter === 'mock' ? ' · 演示' : '') + (device.enabled === false ? ' · 已停用' : '');
          list.append(row);
        });
      } catch (error) { list.textContent = '暂时无法读取网关设备。'; }
    });
    window.addEventListener('lingxi-ui-page', event => {
      if (event.detail.page === 'iot') refresh();
      else ui('token').value = '';
    });
  }

  window.lingxiIot = { mount };
})();
