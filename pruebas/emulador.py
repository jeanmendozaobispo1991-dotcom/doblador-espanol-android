"""Prueba la aplicación en un Android virtual: modo Gemini (servidor falso) y modo gratis (página falsa, traductor y voz reales)."""
import atexit, os, re, subprocess, time, xml.etree.ElementTree as ET
PKG = 'pe.doblador.app'
fallas = []
def guardar_registro():
    x = adb('logcat', '-d'); open('salida/log.txt', 'w').write(x)
    i = x.find('FATAL EXCEPTION')
    if i >= 0: print('CIERRE', x[i:i+2500].replace('\n', '\nCIERRE '))
atexit.register(guardar_registro)
def adb(*a):
    return subprocess.run(['adb', *a], capture_output=True, text=True).stdout
def sh(c): return adb('shell', c)
def foto(n):
    with open(f'salida/{n}.png', 'wb') as f: f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout)
def nodos():
    for _ in range(4):
        sh('uiautomator dump --windows /sdcard/v.xml'); x = sh('cat /sdcard/v.xml')
        if x.startswith('<?xml'): return list(ET.fromstring(x).iter('node'))
        time.sleep(2)
    return []
def tocar(texto):
    for n in nodos():
        if texto in (n.get('text') or n.get('content-desc') or ''):
            a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
            sh(f'input tap {(a+c)//2} {(b+d)//2}'); time.sleep(1.5); return True
    print('NO ENCONTRÉ', texto, [n.get('text') for n in nodos() if n.get('text')]); return False
def comprobar(n, ok):
    print('BIEN ' if ok else 'FALLA', n)
    if not ok: fallas.append(n)

sh('settings put global hide_error_dialogs 1'); time.sleep(25)  # el Android virtual tarda en asentarse
sh('mkdir -p /sdcard'); adb('install', '-r', 'tono.apk'); print(adb('install', '-r', '-g', 'app.apk'))
sh(f'appops set {PKG} SYSTEM_ALERT_WINDOW allow'); sh(f'appops set {PKG} PROJECT_MEDIA allow'); adb('logcat', '-c')
sh(f'am start -W -n {PKG}/.MainActivity'); time.sleep(3); foto('1_inicio')
tocar('Pega aquí'); sh('input text buena'); sh('input keyevent 4'); time.sleep(1)
abajo = lambda: (sh('input swipe 500 1900 500 300 300'), time.sleep(1.5))
abajo(); abajo(); foto('1b_voces'); tocar('Imitar la voz'); foto('1c_gemini'); tocar('Kore')
comprobar('muestra varias voces del celular', tocar('Automática')); foto('1d_lista'); comprobar('se puede elegir otra voz', tocar('Voz 2')); time.sleep(4); foto('1e_elegida')
sh('input swipe 500 500 500 2000 300'); sh('input swipe 500 500 500 2000 300'); time.sleep(1)
tocar('Iniciar doblaje'); foto('1f_apps')
def elegir_app():
    for _ in range(8):
        for n in nodos():
            if n.get('text') == 'Tono' and n.get('package') == PKG:    # en nuestra ventana, no en el menú de Android
                a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds'))); sh(f'input tap {(a+c)//2} {(b+d)//2}'); time.sleep(2); return True
        if not any(n.get('package') == PKG for n in nodos()): print('FALLA la app ya no está en pantalla'); return False
        sh('input swipe 500 1500 500 1000 400'); time.sleep(1)
    return False
comprobar('se elige la app en la ventana', elegir_app()); time.sleep(3); foto('2_iniciado')
comprobar('abre la app elegida', 'pe.doblador.tono' in sh('dumpsys activity activities | grep -i resumedactivity')); time.sleep(18); foto('3_doblando')
if not os.path.exists('gem.log'): foto('falla'); print('\n'.join('CIERRE ' + l for l in adb('logcat', '-d').splitlines() if 'pe.doblador' in l and 'uiautomator' not in l and 'Accessib' not in l)[-5000:]); raise SystemExit('FALLA la app no se conectó')
log = open('gem.log').read(); print(log)
comprobar('cambia al modelo anterior si el nuevo no existe', 'setup 2' in log and '3.5-live' in log)
linea = lambda n: next((l for l in log.splitlines() if l.startswith(f'setup {n} ')), '')
comprobar('pide la voz elegida a Gemini', 'Kore' in linea(1) and 'Kore' not in linea(2))
comprobar('escucha a la otra aplicación', any(int(m) > 3000 for m in re.findall(r'audio \d+ \d+ 3200 (\d+)', log)))
comprobar('se reconecta tras un corte', 'corte 2' in log and 'setup 3' in log)
comprobar('renueva la conexión cuando Google avisa', 'goaway 3' in log and 'setup 4' in log)
time.sleep(12); lc = adb('logcat', '-d')
comprobar('acelera cuando se atrasa y vuelve a la normalidad', 'velocidad 1.4' in lc and lc.rfind('velocidad 1.0') > lc.find('velocidad 1.4'))
comprobar('no corta la voz sin motivo', 'Doblador: otro video' not in lc)
sh('am start -S -W -n pe.doblador.tono/.Tono'); time.sleep(4)
comprobar('corta la voz al pasar a otro video', 'Doblador: otro video' in adb('logcat', '-d'))
comprobar('baja el sonido del video', 'foco -3' in lc or re.search(r'duck', sh('dumpsys audio'), re.I) is not None)
print([l for l in lc.splitlines() if ' Tono' in l][:6])
print(sh('dumpsys audio | grep -iE "duck|pe.doblador" | head -20'))
sh('input keyevent 3'); time.sleep(1)
comprobar('el botón flotante detiene', tocar('✕')); time.sleep(2)
comprobar('el servicio terminó', 'ServicioDoblaje' not in sh(f'dumpsys activity services {PKG}'))
sh('am force-stop pe.doblador.tono')
for i, v in enumerate(['jNQXAC9IVRw']):
    sh(f'am start -W -a android.intent.action.SEND -t text/plain -n {PKG}/.YoutubeActivity --es android.intent.extra.TEXT "https://youtu.be/{v}?si=abc"')
    time.sleep(20); foto(f'4_gratis{i}a'); time.sleep(15); foto(f'4_gratis{i}b')
log = adb('logcat', '-d'); open('salida/log.txt', 'w').write(log)
print('\n'.join(l for l in log.splitlines() if 'disponible:' not in l and re.search(r'I Doblador|W Doblador|DobladorWeb.*dbl|E AndroidRuntime', l))[-9000:])
print('Voces:', *sorted(set(re.findall(r'disponible: (.*)', log)))[:12], sep='\nVOZ ')
comprobar('sin cierres inesperados', f'Process: {PKG}' not in log)
comprobar('modo gratis empieza a doblar', 'gratis: activo' in log)
frases = re.findall(r'I Doblador: voz [\d.]+ (.*)', log); print(frases)
comprobar('traduce y habla en español', len(set(frases)) >= 4 and any('arroz' in f for f in frases) and not any('Today' in f for f in frases))
comprobar('el modo gratis usa la voz elegida', (lambda p, e: bool(p and e) and p[-1] == e[-1] and p[-1] != 'es-us-x-esc')(re.findall(r'voz probada: (\S+?)-(?:local|network)', log), re.findall(r'voz elegida: (\S+?)-(?:local|network)', log)))
raise SystemExit(1 if fallas else 0)
