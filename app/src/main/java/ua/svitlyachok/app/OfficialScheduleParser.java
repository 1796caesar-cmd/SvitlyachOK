package ua.svitlyachok.app;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;

/** Reads only dated, complete rows of the public ZTOE schedule. Unknown colours fail closed. */
final class OfficialScheduleParser {
    private static final Pattern BLOCK=Pattern.compile("(?is)<tr\\b[^>]*>((?:[^<]++|<(?!tr\\b|/tr\\b))*)</tr\\s*>|<b\\b[^>]*>(.*?)</b\\s*>");
    private static final Pattern CELL=Pattern.compile("(?is)<(?:td|th)\\b([^>]*)>(.*?)</(?:td|th)\\s*>");
    private static final Pattern DATE=Pattern.compile("(?<![0-9])([0-9]{2}\\.[0-9]{2}\\.[0-9]{4})(?![0-9])");
    private static final Pattern GROUP=Pattern.compile("(?i)pidcherga_id\\s*=\\s*([0-9]+)(?![0-9])");
    private static final Pattern COLOUR=Pattern.compile("(?i)(?:background(?:-color)?\\s*:\\s*|bgcolor\\s*=\\s*[\"']?)(#[0-9a-f]{3,8}\\b|rgb\\s*\\([^)]*\\)|white|red)");
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("dd.MM.uuuu",Locale.ROOT).withResolverStyle(java.time.format.ResolverStyle.STRICT);
    private static String text(String s){return s.replaceAll("(?is)<[^>]*>"," ").replaceAll("(?i)&(?:nbsp|#160|#xA0);"," ").replace('\u00a0',' ').replaceAll("\\s+"," ").trim();}
    private static List<LocalDate> dates(String s){ArrayList<LocalDate> out=new ArrayList<>();Matcher m=DATE.matcher(s);while(m.find())try{LocalDate d=LocalDate.parse(m.group(1),FORMAT);if(!out.contains(d))out.add(d);}catch(Exception ignored){}return out;}
    private static int colour(String html){Matcher m=COLOUR.matcher(html);int state=-1;while(m.find()){String c=m.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+","");int v=(c.equals("#fff")||c.equals("#ffffff")||c.equals("white")||c.equals("rgb(255,255,255)"))?0:(c.equals("#f33")||c.equals("#ff3333")||c.equals("rgb(255,51,51)"))?1:-1;if(v<0)return -1;if(state>=0&&state!=v)return -1;state=v;}return state;}
    /** Returns date -> 48 half-hour slots, true = outage. */
    static Map<LocalDate,boolean[]> parse(String html,String group)throws IOException {
        if(!group.matches("[1-6]\\.[12]"))throw new IOException("Невідома підчерга");
        int id=(group.charAt(0)-'1')*2+(group.charAt(2)-'0');
        Map<LocalDate,boolean[]> result=new LinkedHashMap<>();
        List<LocalDate> active=Collections.emptyList();Matcher blocks=BLOCK.matcher(html);
        while(blocks.find()){
            if(blocks.group(2)!=null){String t=text(blocks.group(2));if(DATE.matcher(t).matches())active=dates(t);continue;}
            String row=blocks.group(1),label=text(row);List<LocalDate> rowDates=dates(label);
            if(!rowDates.isEmpty()&&!GROUP.matcher(row).find()&&(label.contains("Підчерга")||label.contains("Черга")||label.matches("[0-9. ]+")||label.contains("00:00"))){active=rowDates;continue;}
            if(active.isEmpty())continue;
            Matcher cells=CELL.matcher(row);ArrayList<Integer> slots=new ArrayList<>(),linkedSlots=new ArrayList<>();boolean matched=false,invalid=false;
            while(cells.find()){
                String inner=cells.group(2),t=text(inner);Matcher g=GROUP.matcher(cells.group(1)+" "+inner);
                if(!matched){if(t.equals(group)&&g.find()&&Integer.parseInt(g.group(1))==id)matched=true;continue;}
                if(t.matches("[1-6]\\.[12]")){invalid=true;break;}
                int state=colour(cells.group(1)+" "+inner);
                if(state<0){ // separator cells are permitted only when they are not schedule links or coloured cells
                    if(GROUP.matcher(cells.group(1)+" "+inner).find()||COLOUR.matcher(cells.group(1)+" "+inner).find()){invalid=true;break;}
                    continue;
                }
                // An unknown/non-empty legend or hour label must not become a slot.
                if(!t.isEmpty()){invalid=true;break;}
                slots.add(state);if(g.find())linkedSlots.add(state);
            }
            if(linkedSlots.size()==48*active.size())slots=linkedSlots;
            if(!matched||invalid||slots.size()!=48*active.size())continue;
            for(int d=0;d<active.size();d++){boolean[] values=new boolean[48];for(int i=0;i<48;i++)values[i]=slots.get(d*48+i)==1;result.put(active.get(d),values);}
        }
        if(result.isEmpty())throw new IOException("Не розпізнано датований графік Житомиробленерго");return result;
    }
    static String hourCode(boolean first,boolean second){return first?(second?"no":"first"):(second?"second":"yes");}
}
