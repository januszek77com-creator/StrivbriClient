'use strict'
const http = require('http')
const fs = require('fs')
const path = require('path')
const bedrock = require('bedrock-protocol')

const MAX_BOTS = 20
const PORT = 8080
const bots = new Map() // nazwa konta -> { client, status, info }

function stop (name) {
  const bot = bots.get(name)
  if (!bot) return
  bots.delete(name)
  try { bot.client.close() } catch {}
}

function start (name, host, port) {
  if (!/^[A-Za-z0-9_-]{1,24}$/.test(name)) throw new Error('Nazwa konta: litery, cyfry, _ lub -')
  if (!/^[A-Za-z0-9.-]{1,253}$/.test(host)) throw new Error('Zły adres serwera')
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Zły port')
  const old = bots.get(name)
  if (old && !old.done) throw new Error('To konto już jest włączone')
  if (!old && bots.size >= MAX_BOTS) throw new Error('Limit ' + MAX_BOTS + ' botów')

  const bot = { status: 'łączenie', info: '', done: false }
  const set = (status, info = '') => { bot.status = status; bot.info = info }
  const end = (status, info) => { if (!bot.done) { bot.done = true; set(status, info) } }

  bot.client = bedrock.createClient({
    host,
    port,
    username: name, // klucz zapisanego logowania, nick bierze się z konta
    offline: false,
    profilesFolder: path.join(__dirname, 'konta'),
    onMsaCode: d => set('zaloguj konto', d.verification_uri + ' kod: ' + d.user_code)
  })
  bots.set(name, bot)

  // bot usunięty w trakcie łączenia nie może zostać na serwerze
  const alive = () => { if (bots.get(name) === bot) return true; try { bot.client.close() } catch {} return false }
  bot.client.on('join', () => { if (alive()) set('wchodzi') })
  bot.client.on('spawn', () => { if (alive()) set('na serwerze') })
  bot.client.on('kick', p => end('wyrzucony', String(p?.message || p?.reason || '')))
  bot.client.on('error', e => end('błąd', String(e?.message || e)))
  bot.client.on('close', () => end('rozłączony', ''))
}

const json = (res, code, data) => {
  res.writeHead(code, { 'Content-Type': 'application/json' })
  res.end(JSON.stringify(data))
}

const server = http.createServer((req, res) => {
  // tylko ten telefon: blokuje inne strony próbujące sterować panelem
  if (![`127.0.0.1:${server.address().port}`, `localhost:${server.address().port}`].includes(req.headers.host)) return json(res, 403, {})
  if (req.method === 'GET' && req.url === '/') {
    res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' })
    return res.end(fs.readFileSync(path.join(__dirname, 'menu.html')))
  }
  if (req.method === 'GET' && req.url === '/bots') {
    return json(res, 200, [...bots].map(([name, b]) => ({ name, status: b.status, info: b.info })))
  }
  if (req.method !== 'POST' || req.headers['content-type'] !== 'application/json') return json(res, 404, {})
  let body = ''
  req.on('data', c => { body += c; if (body.length > 2000) req.destroy() })
  req.on('end', () => {
    try {
      const d = JSON.parse(body)
      if (req.url === '/start') start(String(d.name), String(d.host), Number(d.port))
      else if (req.url === '/stop') stop(String(d.name))
      else if (req.url === '/stopall') [...bots.keys()].forEach(stop)
      else return json(res, 404, {})
      json(res, 200, { ok: true })
    } catch (e) {
      json(res, 400, { error: e.message })
    }
  })
})

server.listen(PORT, '127.0.0.1', () => console.log('Otwórz w przeglądarce: http://127.0.0.1:' + PORT))
