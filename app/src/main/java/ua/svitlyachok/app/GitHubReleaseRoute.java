package ua.svitlyachok.app;

import java.io.IOException;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Direct public GitHub releases, pinned to the exact version in the official redirect. */
final class GitHubReleaseRoute {
    private static final Pattern VERSION=Pattern.compile("^v0\\.1\\.([0-9]+)$");
    private static final Pattern REPO=Pattern.compile("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$");
    static boolean canUsePublicRoute(int status){return status==403||status==429;}
    private static String base(String repo)throws IOException{
        if(repo==null||!REPO.matcher(repo).matches())throw new IOException("Некоректний репозиторій GitHub");
        return "https://github.com/"+repo;
    }
    static String latestUrl(String repo)throws IOException{return base(repo)+"/releases/latest";}
    static long versionCode(String tag)throws IOException{
        Matcher m=VERSION.matcher(tag==null?"":tag);
        if(!m.matches())throw new IOException("Невідомий формат версії Release");
        try{
            long code=Long.parseLong(m.group(1));
            if(code<0||code>=Integer.MAX_VALUE)throw new NumberFormatException();
            return code+1;
        }catch(NumberFormatException ex){throw new IOException("Некоректний номер версії Release");}
    }
    static String tagFromReleaseUrl(String repo,URL url)throws IOException{
        base(repo);
        String prefix="/"+repo+"/releases/tag/";
        if(url==null||!"https".equalsIgnoreCase(url.getProtocol())||!"github.com".equalsIgnoreCase(url.getHost())||
           url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443)||
           !url.getPath().regionMatches(true,0,prefix,0,prefix.length()))
            throw new IOException("GitHub не надав адресу публічного релізу");
        String tag=url.getPath().substring(prefix.length());
        versionCode(tag);return tag;
    }
    static String downloadUrl(String repo,String tag)throws IOException{
        versionCode(tag);return base(repo)+"/releases/download/"+tag+"/SvitlyachOK-"+tag.substring(1)+".apk";
    }
    static long expectedSize(long metadata,long response,long limit)throws IOException{
        // A public release URL can use chunked transfer; a size is not required,
        // but the same hard limit and cryptographic APK validation always apply.
        if(metadata>limit||response>limit||response==0||(metadata>0&&response>0&&metadata!=response))
            throw new IOException("Неприпустимий або неправильний розмір APK");
        return metadata>0?metadata:response>0?response:-1;
    }
}
