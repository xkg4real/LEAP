"""9단계. 가중치를 commonMain 에 그대로 둘 수 있는 Kotlin 문자열 상수로 바꾼다. 한 상수는 60,000글자(모두 ASCII 라 60,000바이트)로 JVM 한도 65,535바이트보다 작다."""
import base64; from common import *
def main():
    d=os.path.join(OUT,'kotlin'); os.makedirs(d,exist_ok=True)
    for f,name in (('intent.bin','AskIntentData'),('names.bin','AskNamesData')):
        b=base64.b64encode(open(os.path.join(OUT,f),'rb').read()).decode(); p=[b[i:i+60000] for i in range(0,len(b),60000)]
        with open(os.path.join(d,name+'.kt'),'w') as g:
            g.write(f'package io.github.xkg4real.leap.assistant\n\n// 자동으로 만든 파일. 손으로 고치지 않는다. {f} 를 base64 로 적고 {len(p)}개로 나눴다.\ninternal object {name} {{\n')
            for i,x in enumerate(p): g.write(f'    private const val P{i} = "{x}"\n')
            g.write('    val parts: List<String> get() = listOf('+', '.join(f'P{i}' for i in range(len(p)))+')\n}\n')
        print(name,len(p),'개',len(b),'글자')
if __name__=='__main__': main()
