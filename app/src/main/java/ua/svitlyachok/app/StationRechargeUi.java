package ua.svitlyachok.app;

import android.widget.*;
import java.util.*;

/** Native tiles, matching the existing autonomy section. */
final class StationRechargeUi {
    static void settings(MainActivity a,LinearLayout card){
        Switch toggle=AutonomyLoadUi.toggle(a,"Автоматичний облік заряджань",StationRecharge.enabled(a));
        a.add(card,toggle,9);toggle.setOnCheckedChangeListener((v,on)->{StationRecharge.setEnabled(a,on);if(on)StationRecharge.requestHistory(a,false);AutonomyForecast.sync(a);a.render();});
        if(!StationRecharge.enabled(a))return;
        a.add(card,Autonomy.smallButton(a,"Поріг заряджання: "+StationRecharge.threshold(a)+" Вт",()->thresholdDialog(a)),5);
        a.add(card,Autonomy.smallButton(a,"Допустима втрата зв’язку: "+StationRecharge.gapMinutes(a)+" хв",()->gapDialog(a)),5);
        String id=Sockets.primary(a);
        a.add(card,a.text(id.isEmpty()?"Потрібна основна Wi-Fi розетка":"Дані: "+Sockets.name(a,id)+" (основна розетка)",12,a.MUTED,false),5);
        if(!Power.enabled(a))a.add(card,a.text("Увімкніть моніторинг споживання.",12,a.YELLOW,true),5);
    }
    private static void thresholdDialog(MainActivity a){
        Autonomy.Modal modal=new Autonomy.Modal(a,"Поріг заряджання");
        modal.add(a.text("Потужність основної розетки, Вт",14,a.MUTED,false),10);
        EditText field=Autonomy.numberField(a,6,26,"Поріг заряджання у ватах");
        field.setText(String.valueOf(StationRecharge.threshold(a)));modal.add(field,8);
        modal.add(Autonomy.smallButton(a,"Стандартне значення: 500 Вт",()->field.setText("500")),5);
        modal.add(a.text("Понад поріг — заряджання. Після зміни порога останні 3 доби перераховуються за новим значенням.",12,a.MUTED,false),8);
        modal.actions("Зберегти",()->{
            try{int watts=Integer.parseInt(field.getText().toString().trim());StationRecharge.setThreshold(a,watts);StationRecharge.requestHistory(a,false);modal.dialog.dismiss();a.render();}
            catch(IllegalArgumentException ex){modal.error("Введіть потужність від 1 до 100 000 Вт.");}
        });modal.show();
    }
    private static void gapDialog(MainActivity a){
        Autonomy.Modal modal=new Autonomy.Modal(a,"Допустима втрата зв’язку");
        modal.add(a.text("Максимальна тривалість, хвилин",14,a.MUTED,false),10);
        EditText field=Autonomy.numberField(a,2,26,"Допустима втрата зв’язку у хвилинах");
        field.setText(String.valueOf(StationRecharge.gapMinutes(a)));modal.add(field,8);
        modal.add(Autonomy.smallButton(a,"Стандартне значення: 5 хв",()->field.setText("5")),5);
        modal.add(a.text("0 — не допускати підтверджених розривів. Короткі прогалини позначаються як приблизні. Затримка звичайних сповіщень не змінюється.",12,a.MUTED,false),8);
        modal.actions("Зберегти",()->{
            try{StationRecharge.setGapMinutes(a,Integer.parseInt(field.getText().toString().trim()));StationRecharge.requestHistory(a,false);modal.dialog.dismiss();a.render();}
            catch(IllegalArgumentException ex){modal.error("Введіть число від 0 до 60 хвилин.");}
        });modal.show();
    }
    static void show(MainActivity a){
        if(!StationRecharge.enabled(a))return;
        LinearLayout card=a.accordionTile(a.body),heading=a.horizontal();a.accordionHeading(heading);
        heading.addView(a.text("Підзаряджання станції",19,a.WHITE,true),new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(a.text(a.autonomyRechargeExpanded?"⌃":"⌄",24,a.YELLOW,true));card.addView(heading);
        a.press(heading,()->{a.autonomyRechargeExpanded=!a.autonomyRechargeExpanded;if(!a.autonomyRechargeExpanded){a.autonomyRechargeHistoryExpanded=false;a.autonomyChargeExpanded.clear();}a.render();});
        if(!a.autonomyRechargeExpanded)return;
        // A revised history algorithm automatically imports once for this configuration.
        StationRecharge.requestHistory(a,false);
        RechargeCycleMath.State s=StationRecharge.view(a);
        String id=Sockets.primary(a);boolean monitoring=Store.prefs(a).getBoolean("monitor_enabled",false);
        long now=System.currentTimeMillis();
        List<Store.Event> events=Store.events(a);Store.Event grid=events.isEmpty()?null:events.get(events.size()-1);
        boolean live=monitoring&&MonitorService.visibleConnected&&grid!=null;
        boolean online=live&&grid.online;
        String status;
        if(id.isEmpty())status="Оберіть основну розетку";
        else if(!Power.enabled(a))status="Моніторинг споживання вимкнено";
        else if(!monitoring)status="Моніторинг розетки вимкнено";
        else if(!live)status="Очікуємо зв’язок із розеткою";
        else if(!online)status="Світла немає";
        else if(!s.fresh(now))status="Очікуємо свіжі показники потужності";
        else if(s.charging>0)status=s.lowSince>0?"Перевіряємо завершення заряджання":"Заряджання триває";
        else if(s.afterOutage)status="Очікуємо завершення заряджання після відключення";
        else if(s.continuous&&s.full>0)status="Заряджання завершено";
        else status="Очікуємо перший цикл заряджання";
        a.add(card,a.text(status,15,online&&s.charging==0&&s.continuous&&s.fresh(now)?0xff9ee8a5:a.MUTED,true),7);
        int estimate=online&&Power.enabled(a)?s.estimate(now):-1;
        if(estimate>=0){a.add(card,a.text("Поточний прогнозований заряд",12,a.MUTED,false),7);a.add(card,a.text("≈ "+estimate+"%",29,a.YELLOW,true),2);}
        if(s.charging>0&&online)a.add(card,a.text("Початок: "+a.date(s.charging),13,a.WHITE,false),4);
        if(s.full>0)a.add(card,a.text("Останнє завершення: "+a.date(s.full),13,a.MUTED,false),5);
        double avg=s.average();
        a.add(card,a.text("Середній час 100% → 95%",14,a.WHITE,true),10);
        a.add(card,a.text(Double.isFinite(avg)?MainActivity.duration(Math.round(avg)):s.excludedCount()>0?"Немає врахованих циклів":"Поки немає повного циклу",Double.isFinite(avg)?24:15,Double.isFinite(avg)?a.YELLOW:a.MUTED,true),3);
        if(Double.isFinite(avg)){
            double day=5*24*RechargeCycleMath.HOUR/avg;
            a.add(card,a.text(String.format(new Locale("uk","UA"),"≈ %.1f %%/добу · циклів: %d",day,s.count()),14,a.WHITE,false),3);
        }
        if(s.excludedCount()>0)a.add(card,a.text("Виключено вручну: "+s.excludedCount(),13,a.MUTED,false),4);
        a.add(card,a.text("100% і 95% — умовні рівні. Реальні відключення та довгі прогалини виключаються. Збої через напругу менше 1 хв і допустимі розриви позначаються як приблизні. Тип заряджання можна уточнити вручну.",12,a.MUTED,false),7);
        LinearLayout history=Autonomy.panel(a,card,"Історія заряджань","Заряджань: "+s.cycles.size(),a.autonomyRechargeHistoryExpanded,()->{
            a.autonomyRechargeHistoryExpanded=!a.autonomyRechargeHistoryExpanded;if(!a.autonomyRechargeHistoryExpanded)a.autonomyChargeExpanded.clear();a.render();
        });
        if(history==null)return;
        long scan=StationRecharge.historyAt(a);
        if(scan>0)a.add(history,a.text("Переглянуто 3 доби · "+StationRecharge.historyRows(a)+" замірів · "+a.date(scan),12,a.MUTED,false),4);
        a.add(history,Autonomy.smallButton(a,"Перерахувати останні 3 доби",()->{
            StationRecharge.requestHistory(a,true);
            Toast.makeText(a,StationRecharge.importing()?"Переглядаємо збережені заміри":"Оберіть основну розетку",Toast.LENGTH_SHORT).show();
        }),6);
        if(s.cycles.isEmpty()){a.add(history,a.text("Немає завершених заряджань",13,a.MUTED,false),5);return;}
        for(int i=s.cycles.size()-1;i>=0;i--){
            RechargeCycleMath.Cycle raw=s.cycles.get(i),r=s.effective(raw);boolean excluded=s.excluded(raw),manual=s.manualTopUp(raw);
            String label=r.kind==RechargeCycleMath.TOP_UP?"Підзаряджання":r.kind==RechargeCycleMath.AFTER_OUTAGE?"Після відключення":"Початковий заряд невідомий";
            String key=id+":"+r.from+":"+r.to;
            String timing=a.date(r.from)+" – "+TimelinePanel.fmt(r.to,TimelinePanel.dayStart(r.from)==TimelinePanel.dayStart(r.to)?"HH:mm":"dd.MM · HH:mm");
            String brief=label+" · "+(r.to-r.from<60000?"менше 1 хв":MainActivity.duration(r.to-r.from))+(excluded?" · не враховано":"")+(manual?" · вручну":"");
            LinearLayout row=Autonomy.panel(a,history,timing,brief,a.autonomyChargeExpanded.contains(key),()->{if(!a.autonomyChargeExpanded.remove(key))a.autonomyChargeExpanded.add(key);a.render();});
            if(row==null)continue;
            a.add(row,a.text("Тривалість: "+(r.to-r.from<60000?"менше 1 хв":MainActivity.duration(r.to-r.from))+" · поріг "+r.watts+" Вт",12,a.MUTED,false),3);
            if(r.kind==RechargeCycleMath.TOP_UP&&r.idle>0)a.add(row,a.text("100% → 95%: "+MainActivity.duration(r.idle)+(excluded?" (виключено вручну)":r.missing>s.gapLimit?" (поза допустимим розривом)":manual||r.missing>0?" (приблизно)":""),13,excluded?a.MUTED:a.YELLOW,true),3);
            if(!manual&&r.kind==RechargeCycleMath.AFTER_OUTAGE)a.add(row,a.text("Не враховано автоматично: зафіксовано відключення.",12,a.MUTED,false),3);
            if(manual&&r.idle<=0)a.add(row,a.text("Не враховано: немає часу попереднього завершення заряджання.",12,a.MUTED,false),3);
            if(r.missing>0)a.add(row,a.text("Найдовша врахована прогалина: "+Math.max(1,(r.missing+59999)/60000)+" хв",12,a.MUTED,false),3);
            if(manual||raw.kind!=RechargeCycleMath.TOP_UP){
                a.add(row,Autonomy.smallButton(a,manual?"Повернути автоматичний тип":"Позначити як підзаряджання",()->{
                    if(!StationRecharge.setTopUp(a,id,raw.from,raw.to,!manual))Toast.makeText(a,"Історія змінилася. Спробуйте ще раз.",Toast.LENGTH_SHORT).show();
                    AutonomyForecast.sync(a);a.render();
                }),5);
            }
            Switch omit=AutonomyLoadUi.toggle(a,"Не враховувати",excluded);
            a.add(row,omit,4);omit.setOnCheckedChangeListener((v,on)->{
                if(!StationRecharge.setExcluded(a,id,r.from,r.to,on))Toast.makeText(a,"Історія змінилася. Спробуйте ще раз.",Toast.LENGTH_SHORT).show();
                AutonomyForecast.sync(a);a.render();
            });
        }
    }
}

