b='/home/claude/work/rev/fixed/app/src/main/java/com/tj/linkmeter/'
def sub(f, old, new):
    p=b+f; s=open(p,encoding='utf-8').read(); assert s.count(old)==1,(f,s.count(old)); open(p,'w',encoding='utf-8').write(s.replace(old,new))
sub('TransferEngine.java','boolean selfCopy = sameStore && FsPath.clean(destTop).equals(srcRoot);','boolean selfCopy = sameStore && FsPath.clean(destTop).equalsIgnoreCase(srcRoot); // shared storage ignores capitals: another spelling is the same file')
