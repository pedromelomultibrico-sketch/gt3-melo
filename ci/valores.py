#!/usr/bin/env python3
"""Procura máscaras .hwt no GitHub e lista os números de dados que cada elemento pede
ao relógio (tipo 3 campo 5; tipos 5/7 campos 6/8; e campo 5 de qualquer tipo).
Serve para descobrir o número do TEMPO (temperatura, máx/mín, humidade, ícone)."""
import io, os, sys, json, struct, zipfile, collections, requests
TOK = os.environ.get("GITHUB_TOKEN", "")
CAB = {"Authorization": "Bearer " + TOK} if TOK else {}
CONSULTAS = ["huawei watchface", "huawei watch face hwt", "hwt watchface", "gt3 watchface",
             "huawei theme watchface", "watchface huawei gt", "honor watchface hwt", "hwt weather"]

def varint(b, i):
    v = 0; s = 0
    while True:
        c = b[i]; i += 1; v |= (c & 0x7f) << s; s += 7
        if not c & 0x80: return v, i

def pb(b):
    out = []; i = 0
    while i < len(b):
        k, i = varint(b, i); c, t = k >> 3, k & 7
        if c == 0: raise ValueError
        if t == 0: v, i = varint(b, i); out.append((c, t, v))
        elif t == 2:
            n, i = varint(b, i)
            if i + n > len(b): raise ValueError
            out.append((c, t, b[i:i+n])); i += n
        elif t == 1: out.append((c, t, b[i:i+8])); i += 8
        elif t == 5: out.append((c, t, b[i:i+4])); i += 4
        else: raise ValueError
    return out

def arvore(b, f=0):
    it = pb(b); r = []
    for c, t, v in it:
        filhos = None
        if t == 2 and v and f < 12:
            try: filhos = arvore(v, f + 1)
            except Exception: filhos = None
        r.append((c, t, v, filhos))
    return r

def elementos(itens, acc):
    for c, t, v, f in itens:
        if not f: continue
        d = {x[0]: x for x in f}
        if 1 in d and 2 in d and d[1][1] == 0 and d[2][1] == 0 and 1 <= d[2][2] <= 8 and (3 + d[2][2]) in d and d[3 + d[2][2]][3]:
            tipo = d[2][2]; cont = d[3 + tipo][3]
            nums = {x[0]: x[2] for x in cont if x[1] == 0}
            textos = [x[2].decode("latin1") for x in cont if x[1] == 2 and x[2] and all(32 <= ch < 127 for ch in x[2]) and len(x[2]) < 40]
            acc.append((tipo, nums, textos[:4]))
            continue
        elementos(f, acc)

def analisar(dados):
    z = zipfile.ZipFile(io.BytesIO(dados))
    nome = "com.huawei.watchface" if "com.huawei.watchface" in z.namelist() else ("com.honor.watchface" if "com.honor.watchface" in z.namelist() else None)
    if not nome:
        dentro = [n for n in z.namelist() if n.lower().endswith(".hwt")]
        if not dentro: return None
        return analisar(z.read(dentro[0]))
    b = z.read(nome)
    try:
        zi = zipfile.ZipFile(io.BytesIO(b))
        if "watchface.bin" in zi.namelist(): b = zi.read("watchface.bin")
    except Exception: pass
    xmllen = struct.unpack_from("<H", b, 2)[0]
    acc = []
    elementos(arvore(b[16:16+xmllen]), acc)
    return acc

fich = []
for q in CONSULTAS:
    try:
        r = requests.get("https://api.github.com/search/repositories", params={"q": q, "per_page": 15}, headers=CAB, timeout=30)
        for rep in r.json().get("items", []):
            t = requests.get("https://api.github.com/repos/%s/git/trees/%s?recursive=1" % (rep["full_name"], rep["default_branch"]), headers=CAB, timeout=30)
            if t.status_code != 200: continue
            for n in t.json().get("tree", []):
                if n["path"].lower().endswith(".hwt") and 5000 < n.get("size", 0) < 8_000_000:
                    fich.append("https://raw.githubusercontent.com/%s/%s/%s" % (rep["full_name"], rep["default_branch"], n["path"]))
    except Exception as e:
        print("procura", q, e)
fich = list(dict.fromkeys(fich))
print("mascaras:", len(fich))
global_ = collections.Counter(); onde = collections.defaultdict(set)
for u in fich[:120]:
    try:
        r = requests.get(u, timeout=60)
        acc = analisar(r.content)
        if acc is None: continue
        nomeM = u.rsplit("/", 1)[-1]
        linhas = []
        for tipo, nums, textos in acc:
            fonte = nums.get(5) if tipo == 3 else nums.get(6 if tipo == 5 else 8) if tipo in (5, 7) else nums.get(5)
            chave = "t%d:%s" % (tipo, fonte)
            global_[chave] += 1; onde[chave].add(nomeM)
            linhas.append("t%d %s %s" % (tipo, json.dumps(nums, sort_keys=True), textos))
        print("==", nomeM, len(acc), "elementos")
        for l in linhas: print("   ", l)
    except Exception as e:
        print("falhou", u.rsplit("/", 1)[-1], str(e)[:80])
print("\n==== RESUMO (tipo:fonte -> quantas vezes, exemplos) ====")
for k, n in sorted(global_.items(), key=lambda x: (x[0].split(":")[0], str(x[0]))):
    print(k, n, sorted(onde[k])[:5])
