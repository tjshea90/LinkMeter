b='/home/claude/work/rev/fixed/app/src/main/java/com/tj/linkmeter/'
def sub(f, old, new):
    p=b+f; s=open(p,encoding='utf-8').read(); assert s.count(old)==1,(f,s.count(old)); open(p,'w',encoding='utf-8').write(s.replace(old,new))
sub('FsPath.java','''        return p.equals(d) || p.startsWith(d + "/");
    }

    /** The part of path below dir''','''        // shared storage ignores capitals: "/Music/x" is inside "/music"
        return p.regionMatches(true, 0, d, 0, d.length()) && (p.length() == d.length() || p.charAt(d.length()) == '/');
    }

    /** The part of path below dir''')
