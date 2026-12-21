"""Resolve a pinned Kotlin compiler from the local Gradle cache or Maven Central."""
from pathlib import Path
import sys,os,subprocess,hashlib
base=Path.home()/'.gradle/caches/modules-2/files-2.1'
b=Path(sys.argv[1])
deps="""org.jetbrains.kotlin kotlin-compiler-embeddable 1.9.25
org.jetbrains.kotlin kotlin-stdlib 1.9.25
org.jetbrains.kotlin kotlin-script-runtime 1.9.25
org.jetbrains.kotlin kotlin-reflect 1.6.10
org.jetbrains.intellij.deps trove4j 1.0.20200330
org.jetbrains annotations 13.0"""
paths=[]
for line in deps.splitlines():
 g,a,v=line.split()
 name=f'{a}-{v}.jar'
 f=next((base/g/a/v).glob('*/'+name),None)
 if f is None:
  f=b/name
  subprocess.run(['curl','-fLsS','https://repo.maven.apache.org/maven2/'+g.replace('.','/')+f'/{a}/{v}/{name}','-o',str(f)],check=True)
 paths.append(str(f))
subprocess.run(['java','-cp',os.pathsep.join(paths),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-reflect','-no-stdlib','-jvm-target','1.8','-cp',sys.argv[2]+os.pathsep+paths[1],'-d',str(b/'classes')]+list(map(str,Path('filter').glob('*.kt'))),check=True)
(b/'stdlib').write_text(paths[1])
