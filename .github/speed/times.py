# TESTING ONLY. Prints how long each test took, from Gradle's result files.
import glob, xml.etree.ElementTree as X
rows=[]; suites=[]
for f in glob.glob('app/build/test-results/testDebugUnitTest/*.xml'):
    s=X.parse(f).getroot(); suites.append((float(s.get('time')),int(s.get('tests')),int(s.get('failures'))+int(s.get('errors')),s.get('name').split('.')[-1],s.get('timestamp')))
    for t in s.findall('testcase'): rows.append((float(t.get('time')),s.get('name').split('.')[-1],t.get('name'),t.find('failure') is not None))
print('TOTAL tests',len(rows),'failed',sum(r[3] for r in rows),'sum %.0f'%sum(r[0] for r in rows))
for s in sorted(suites,reverse=True): print('SUITE %.1f %d %d %s %s'%s)
for r in sorted(rows,reverse=True): print('TEST %.2f %s %s%s'%(r[0],r[1],r[2],' FAILED' if r[3] else ''))
