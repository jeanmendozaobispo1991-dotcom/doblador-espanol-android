"""Prueba el lector en un Android virtual: voz del celular real y voz de Gemini falsa."""
import atexit, json, os, re, subprocess, time, xml.etree.ElementTree as ET
PKG = 'pe.lector.app'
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


def registro(): return adb('logcat', '-d', '-s', 'Lector:I', 'AndroidRuntime:E')
def palabras(l): return [(int(a), b) for a, b in re.findall(r'palabra (\d+) (.*)', l)]
def compartir(t): sh(f"am start -W -a android.intent.action.SEND -t text/plain -n {PKG}/.MainActivity --es android.intent.extra.TEXT '{t}'")
def bajar_lista(que):
    for _ in range(8):
        if any(que in (n.get('text') or '') for n in nodos()): return tocar(que)
        sh('input swipe 500 1500 500 900 400'); time.sleep(1)
    return False

sh('settings put global hide_error_dialogs 1'); time.sleep(25)
print(adb('install', '-r', '-g', 'app.apk')); adb('logcat', '-c')
sh(f'am start -W -n {PKG}/.MainActivity'); time.sleep(5); foto('1_inicio')
tocar('Escuchar'); foto('1b_vacio'); comprobar('avisa si no hay texto', any('Primero escribe' in (n.get('text') or '') for n in nodos()))
tocar('Escribe o pega'); sh("input text 'Hola%smundo'"); time.sleep(1); foto('2_teclado')
comprobar('se puede escribir', any('Hola mundo' in (n.get('text') or '') for n in nodos()))
frase = 'Hoy es un buen dia para leer en voz alta. La aplicacion marca cada palabra mientras la dice. Despues se puede pausar y seguir desde el mismo lugar. Tambien guarda el audio para mandarlo por mensaje. Esta es la ultima frase.'
compartir(frase); time.sleep(7); foto('3_leyendo')
l = registro(); comprobar('lee al compartir un texto y marca palabras', len(palabras(l)) >= 3 and palabras(l)[0][0] == 0)
tocar('Pausar'); time.sleep(2); a = palabras(registro()); time.sleep(3); b = palabras(registro())
comprobar('la pausa calla', a == b and 'estado PAUSA' in registro()); foto('4_pausa')
tocar('Seguir'); time.sleep(3); c = palabras(registro())
comprobar('sigue desde el mismo lugar', len(c) > len(b) and c[len(b)][0] == b[-1][0])
time.sleep(22); comprobar('termina de leer', 'estado LIBRE' in registro() and any('Escuchar' == n.get('text') for n in nodos()))
tocar('Guardar audio'); time.sleep(12); foto('5_guardado'); comprobar('guarda el audio', 'guardado content' in registro())
tocar('Cerrar'); f = sh('ls /sdcard/Music/Lector').strip().splitlines(); print(f)
if f: adb('pull', f'/sdcard/Music/Lector/{f[0].strip()}', 'salida/celular.m4a')
tocar('Automática'); foto('6_voces'); comprobar('se elige una voz de Gemini', bajar_lista('Kore')); foto('7_clave')
tocar('Pega aquí'); sh('input text buena'); sh('input keyevent 4'); time.sleep(1); tocar('Guardar'); time.sleep(1)
todo = registro(); adb('logcat', '-c'); largo = ' '.join([frase] * 4); compartir(largo); time.sleep(12); foto('8_gemini')
log = [json.loads(x) for x in open('tts.log')] if os.path.exists('tts.log') else []; print([(x['voz'], x['clave'], len(x['t'])) for x in log])
comprobar('usa la voz y la clave elegidas', log and all(x['voz'] == 'Kore' and x['clave'] == 'buena' for x in log))
comprobar('reintenta si Gemini falla y sigue con las demás partes', len(palabras(registro())) >= 2)
time.sleep(4); comprobar('termina con Gemini', 'estado LIBRE' in registro()); n = len(log)
tocar('Guardar audio'); time.sleep(6); comprobar('guarda la voz de Gemini', 'guardado content' in registro())
comprobar('no vuelve a pedir lo que ya tenía', len(open('tts.log').readlines()) == n)
tocar('Cerrar'); f = sh('ls -t /sdcard/Music/Lector').strip().splitlines()
if f: adb('pull', f'/sdcard/Music/Lector/{f[0].strip()}', 'salida/gemini.m4a')
comprobar('el refuerzo de volumen está activo', re.search(r'refuerzo 60\d(\.\d+)? true', todo) is not None)
comprobar('se puede deshacer el borrado', tocar('Deshacer') and any('Hoy es un buen' in (n.get('text') or '') for n in nodos()))
print(registro()[-2500:]); comprobar('sin cierres inesperados', 'FATAL' not in registro())
raise SystemExit(1 if fallas else 0)
