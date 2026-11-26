package kz.unistudy.app;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/** Native XML-backed journal and timetable. Server remains authoritative for averages and scope. */
public final class AcademicScreens {
    private final MainActivity host;
    private int subjectId, groupId, assessmentId, version;
    private int filterKind, filterWeek;
    private boolean journalInitialized, editorOpen, animateEditor;
    private android.view.View firstGradeRow;
    private JSONObject book;
    private final Map<Integer,String> values = new LinkedHashMap<>();
    private final Map<Integer,String> original = new LinkedHashMap<>();
    private LocalDate selectedDay = LocalDate.parse(Ui.today());
    private boolean monthView = true;
    private LinearLayout loadingDetail;
    private boolean conflict;
    private String bulk = "";
    private static final List<String> KINDS = Arrays.asList("lecture", "sro", "lab");

    public AcademicScreens(MainActivity host) { this.host = host; }
    public void newStudent(int groupId, String groupName, Runnable saved) {
        if(!host.staff() || host.busy()) return;
        LinearLayout form=Ui.form(host);
        Ui.text(form,"Топ: "+groupName);
        EditText fullName=Ui.field(form,"Аты-жөні","",false);
        EditText username=Ui.field(form,"Логин","",false);
        EditText password=Ui.password(form,"Құпиясөз");
        EditText repeat=Ui.password(form,"Құпиясөзді қайталау");
        Ui.text(form,"Студент аккаунты бірден белсенді болады. Логин мен құпиясөзді студентке жеке беріңіз.");
        final AlertDialog[] dialog={null};
        dialog[0]=Ui.dialog(host,"Жаңа студент",form,"Қосу",()->{
            if(host.busy()) return;
            if(value(fullName).isEmpty() || value(fullName).length()>200){Ui.error(fullName,"Аты-жөні: 1–200 таңба");return;}
            if(value(username).length()<3 || value(username).length()>80){Ui.error(username,"Логин: 3–80 таңба");return;}
            String raw=password.getText().toString();
            if(raw.length()<8 || raw.length()>256){Ui.error(password,"Құпиясөз: 8–256 таңба");return;}
            if(!raw.equals(repeat.getText().toString())){Ui.error(repeat,"Құпиясөздер сәйкес емес");return;}
            JSONObject body=Ui.j("full_name",value(fullName),"username",value(username),"password",raw);
            host.run(()->host.api.object("/groups/"+groupId+"/new-student","POST",body),result->{
                password.setText("");repeat.setText("");dialog[0].dismiss();
                host.message("Студент қосылды");saved.run();
            });
        });
    }
    public boolean hasDraft() { return !values.equals(original); }
    public void discardDraft() { values.clear(); values.putAll(original); conflict=false; }
    public void reset() { filterKind=filterWeek=0;journalInitialized=false;editorOpen=false;animateEditor=false;subjectId=groupId=assessmentId=version=0; book=null; values.clear(); original.clear(); conflict=false; bulk=""; selectedDay=LocalDate.parse(Ui.today()); monthView=true; }
    private static LocalDate weekStart(LocalDate day) { return day.minusDays(day.getDayOfWeek().getValue()-1); }
    private static int integer(EditText e) { try { return Integer.parseInt(e.getText().toString().trim()); } catch(Exception ignored) { return 0; } }
    private static String value(EditText e) { return e.getText().toString().trim(); }
    private static void watch(EditText field, java.util.function.Consumer<String> changed) {
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { changed.accept(s.toString()); }
            public void afterTextChanged(Editable e) {}
        });
    }
    private void transition(Runnable action) {
        if(host.busy()) return;
        if(hasDraft()) new AlertDialog.Builder(host).setTitle("Сақталмаған бағалар").setMessage("Жалғастырсаңыз, енгізілген өзгерістер жойылады.").setNegativeButton("Бас тарту",(d,w)->redrawSelection()).setOnCancelListener(d->redrawSelection()).setPositiveButton("Иә",(d,w)->{discardDraft();action.run();}).show();
        else action.run();
    }
    private List<JSONObject> groupsFor(JSONObject subject) {
        List<Integer> ids=Ui.intList(subject==null?new JSONArray():subject.optJSONArray("group_ids"));
        List<JSONObject> result=new ArrayList<>();
        for(JSONObject g:Ui.list(host.groups)) if(ids.contains(g.optInt("id")) && (host.staff() || g.optInt("id")==host.user.optInt("group_id"))) result.add(g);
        return result;
    }
    private static int index(List<JSONObject> rows,int id) { for(int i=0;i<rows.size();i++) if(rows.get(i).optInt("id")==id)return i; return 0; }
    private static int first(List<JSONObject> rows) {return rows.isEmpty()?0:rows.get(0).optInt("id");}
    private void choice(LinearLayout p,String label,List<JSONObject> rows,int id,IntConsumer change) {
        List<String> names=new ArrayList<>();
        for(JSONObject row:rows) names.add(row.optString("name",row.optString("full_name","#"+row.optInt("id"))));
        if(rows.isEmpty()){ Ui.text(p,label+": қолжетімді жазба жоқ"); return; }
        Ui.spinner(p,label,names,index(rows,id),i->{if(i>=0&&i<rows.size()) change.accept(rows.get(i).optInt("id"));});
    }
    private void clearBook() {book=null; assessmentId=version=0; values.clear(); original.clear(); conflict=false;}
    public void journal() {
        firstGradeRow=null;
        if(!journalInitialized){journalInitialized=true;if(host.staff()){filterKind=1;filterWeek=1;}}
        List<JSONObject> subjects=Ui.list(host.subjects);
        if(!subjects.isEmpty() && (subjectId==0 || host.subject(subjectId)==null)) {subjectId=first(subjects);clearBook();}
        List<JSONObject> groups=groupsFor(host.subject(subjectId));
        boolean found=false;for(JSONObject g:groups)if(g.optInt("id")==groupId)found=true;
        if(!found){groupId=first(groups);clearBook();}
        LinearLayout page=host.page(host.staff()?"Бағалар журналы":"Менің бағаларым","");
        choice(page,"Пән",subjects,subjectId,id->{if(id!=subjectId)transition(()->{subjectId=id;groupId=0;clearBook();journal();});});
        LinearLayout journalScope=host.staff()?Ui.row(page):page;
        if(host.staff())choice(journalScope,"Топ",groups,groupId,id->{if(id!=groupId)transition(()->{groupId=id;clearBook();journal();});});
        if(subjectId==0||groupId==0){Ui.text(page,"Пән мен оған тіркелген топ қажет.");return;}
        LinearLayout tools=Ui.row(page);Ui.secondary(tools,"Жаңарту",()->transition(()->{clearBook();journal();}));
        if(book==null){
            Ui.text(page,"Журнал жүктелуде…");
            int sid=subjectId,gid=groupId;
            host.run(()->host.api.object("/gradebook?subject_id="+sid+"&group_id="+gid+filterQuery(),"GET",null),data->{book=data;journal();});
            return;
        }
        if(host.staff())weeklyTable(page);else studentWeeklyTable(page);
        Ui.secondary(tools,"Есеп",()->{LinearLayout info=Ui.form(host);JSONObject policy=book.optJSONObject("policy");Ui.text(info,policy==null?"Есептеу ережесі расталмаған.":policy.optString("explanation","Есептеу ережесі расталмаған."));if(policy!=null)Ui.text(info,Ui.s(policy,"example"));Ui.text(info,"НП және бос мән орташаға кірмейді; 0 есепке кіреді. Кезең орташа мәндері ТК немесе РК емес.");new AlertDialog.Builder(host).setTitle("Есептеу ережелері").setView(Ui.scroll(info)).setPositiveButton("Жабу",null).show();});
        if(host.staff())editorControls(page);
        List<JSONObject> assessments=new ArrayList<>();for(JSONObject a:Ui.list(book.optJSONArray("assessments")))if(matchesAssessment(a))assessments.add(a);
        if(!host.staff())return;
        if(assessments.isEmpty()){Ui.button(page,"Баға қою",()->transition(this::openWeekly));return;}
        boolean hasSelected=false;for(JSONObject a:assessments)if(a.optInt("id")==assessmentId)hasSelected=true;if(!hasSelected)chooseAssessment(preferredWeeklyAssessment(assessments));
        List<String> labels=new ArrayList<>();int selected=0;
        for(int i=0;i<assessments.size();i++){JSONObject a=assessments.get(i);labels.add((a.isNull("week")?"Жалпы":a.optInt("week")+"-апта")+" · "+Ui.s(a,"title")+" · "+Ui.s(a,"date"));if(a.optInt("id")==assessmentId)selected=i;}
        boolean populated=assessmentHasGrades(assessmentId);
        LinearLayout editorActions=Ui.row(page);Ui.button(editorActions,editorOpen?"Өзгерістерді қарау":populated?"Өзгерту":"Баға қою",()->{if(editorOpen){previewGrades();return;}editorOpen=true;animateEditor=true;redrawSelection(true);});if(editorOpen)Ui.secondary(editorActions,"Жабу",()->{editorOpen=false;redrawSelection();});
        if(!editorOpen){animateEditor=false;return;}
        LinearLayout editor=Ui.form(host);editor.setPadding(0,0,0,0);editor.setContentDescription("Апта бағаларын өңдеу");page.addView(editor);
        if(animateEditor&&android.animation.ValueAnimator.areAnimatorsEnabled()){editor.setAlpha(.72f);editor.animate().alpha(1f).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();}animateEditor=false;
        Ui.text(editor,"НП — қатыспады · бос — баға жоқ");
        android.widget.TextView selectedLabel=Ui.text(editor,Ui.s(assessments.get(selected),"title"));selectedLabel.setContentDescription("Таңдалған жұмыс");
        if(assessments.size()>1)Ui.secondary(editor,"Алдыңғы жұмыстар · "+assessments.size(),()->new AlertDialog.Builder(host).setTitle("Сақталған жұмыстар").setItems(labels.toArray(new String[0]),(dialog,index)->transition(()->{chooseAssessment(assessments.get(index));editorOpen=true;journal();})).setNegativeButton("Жабу",null).show());
        if(conflict){
            Ui.text(editor,"Журнал басқа құрылғыда өзгертілді. Енгізілген бағалар сақталды. Сервердегі мәндерді жүктеп, салыстырыңыз.");
            Ui.button(editor,"Сервердегі бағаларды салыстыру",this::reviewConflict);
        }
        LinearLayout bulkRow=Ui.row(editor);EditText fill=Ui.field(bulkRow,"Барлығына",bulk,false);watch(fill,s->bulk=s);
        Ui.secondary(bulkRow,"Қолдану",()->{if(host.busy())return;if(!Rules.validGrade(value(fill))){Ui.error(fill,"0–100 немесе НП енгізіңіз");return;}String v=Rules.canonicalGrade(value(fill));for(Integer uid:values.keySet())values.put(uid,v==null?"":v);journal();});
        for(JSONObject student:Ui.list(book.optJSONArray("students"))){
            int uid=student.optInt("id");LinearLayout card=Ui.compactCard(editor),row=Ui.row(card);if(firstGradeRow==null)firstGradeRow=card;
            android.widget.TextView name=Ui.text(row,Ui.s(student,"full_name"));name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setTextColor(host.getColor(R.color.ink));name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,2));
            EditText field=Ui.field(row,"Баға",values.getOrDefault(uid,""),false);field.setContentDescription(Ui.s(student,"full_name")+" · Баға");
            watch(field,value->{values.put(uid,value);if(!Rules.validGrade(value))field.setError("0–100 немесе НП");});
            android.widget.Button absent=Ui.secondary(row,"НП",()->field.setText("NP"));absent.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(host,48),Ui.dp(host,48)));absent.setPadding(0,0,0,0);absent.setContentDescription(Ui.s(student,"full_name")+" · НП");
        }
        Ui.button(editor,"Топ бағаларын сақтау",this::previewGrades);
        Ui.secondary(editor,"Өзгерістерді тастау",()->transition(()->journal()));
        int deleting=assessmentId;
        Ui.danger(editor,"Бағалау бағанын жою",()->host.confirm("Бағалауды жою", "Осы бағандағы барлық бағалар жойылады.",()->{if(host.busy())return;host.run(()->host.api.object("/assessments/"+deleting,"DELETE",null),r->{clearBook();journal();});}));
    }
    private boolean assessmentHasGrades(int id){for(JSONObject entry:Ui.list(book.optJSONArray("entries")))if(entry.optInt("assessment_id")==id&&!entry.isNull("value")&&!Ui.s(entry,"value").isEmpty())return true;return false;}
    private void editorControls(LinearLayout page){
        Ui.gap(page,12);LinearLayout segments=Ui.row(page);segments.setContentDescription("Сабақ түрі");for(int i=0;i<KINDS.size();i++){final int selected=i+1;android.widget.Button button=selected==filterKind?Ui.button(segments,Ui.kind(KINDS.get(i)),()->{}):Ui.secondary(segments,Ui.kind(KINDS.get(i)),()->{});button.setSelected(selected==filterKind);button.setContentDescription("Сабақ түрі · "+Ui.kind(KINDS.get(i)));button.setOnClickListener(view->transition(()->{filterKind=selected;resetEditorSelection();redrawSelection();}));}
        android.widget.HorizontalScrollView strip=new android.widget.HorizontalScrollView(host);strip.setContentDescription("Аптаны таңдау");strip.setHorizontalScrollBarEnabled(false);page.addView(strip,new LinearLayout.LayoutParams(-1,-2));LinearLayout weeks=Ui.form(host);weeks.setPadding(0,0,0,0);weeks.setOrientation(LinearLayout.HORIZONTAL);strip.addView(weeks);for(int w=1;w<=15;w++){final int week=w;android.widget.Button button=w==filterWeek?Ui.button(weeks,String.valueOf(w),()->selectWeek(week)):Ui.secondary(weeks,String.valueOf(w),()->selectWeek(week));button.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(host,48),Ui.dp(host,48)));button.setPadding(0,0,0,0);button.setContentDescription("Өңдеу аптасы "+w);button.setSelected(w==filterWeek);}strip.post(()->strip.scrollTo(Ui.dp(host,48*Math.max(0,filterWeek-3)),0));
        Ui.title(page,filterWeek+"-апта · "+Ui.kind(KINDS.get(Math.max(0,filterKind-1))));
    }
    private void resetEditorSelection(){assessmentId=version=0;values.clear();original.clear();conflict=false;bulk="";editorOpen=false;animateEditor=true;}
    private void selectWeek(int week){if(week==filterWeek)return;transition(()->{filterWeek=week;resetEditorSelection();redrawSelection();});}
    private void redrawSelection(){redrawSelection(false);}
    private void redrawSelection(boolean revealEditor){
        android.view.View body=host.findViewById(R.id.page_body);int y=body!=null&&body.getParent() instanceof android.widget.ScrollView?((android.widget.ScrollView)body.getParent()).getScrollY():0;
        journal();android.view.View next=host.findViewById(R.id.page_body),target=firstGradeRow;
        if(next==null||!(next.getParent() instanceof android.widget.ScrollView))return;
        next.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){public void onGlobalLayout(){
            if(next.getViewTreeObserver().isAlive())next.getViewTreeObserver().removeOnGlobalLayoutListener(this);
            if(!(next.getParent() instanceof android.widget.ScrollView))return;android.widget.ScrollView scroll=(android.widget.ScrollView)next.getParent();
            if(revealEditor&&target!=null&&target.isAttachedToWindow()){android.graphics.Rect bounds=new android.graphics.Rect();target.getDrawingRect(bounds);scroll.offsetDescendantRectToMyCoords(target,bounds);scroll.scrollTo(0,Math.max(0,bounds.top-Ui.dp(host,12)));}
            else scroll.scrollTo(0,y);
        }});
    }

    private void weekHeader(LinearLayout row,int week,int width){android.widget.TextView label=cell(row,String.valueOf(week),width,true);label.setContentDescription("Журнал аптасы "+week);markWeek(label,week,true);label.setOnClickListener(view->selectWeek(week));}
    private void markWeek(android.widget.TextView cell,int week,boolean header){boolean selected=week==filterWeek;cell.setSelected(selected);if(selected){cell.setBackgroundColor(host.getColor(header?R.color.indigo:R.color.lavender));cell.setTextColor(host.getColor(header?R.color.surface:R.color.ink));if(header&&animateEditor&&android.animation.ValueAnimator.areAnimatorsEnabled()){cell.setAlpha(.7f);cell.animate().alpha(1f).setDuration(160).start();}}}
    private JSONObject preferredWeeklyAssessment(List<JSONObject> assessments){
        JSONObject oldest=null,graded=null;for(JSONObject assessment:assessments){int id=assessment.optInt("id");if(oldest==null||id<oldest.optInt("id"))oldest=assessment;for(JSONObject entry:Ui.list(book.optJSONArray("entries")))if(entry.optInt("assessment_id")==id&&!entry.isNull("value")&&(graded==null||id<graded.optInt("id")))graded=assessment;}return graded==null?oldest:graded;
    }
    private void openWeekly(){
        if(!host.staff()||host.busy()||filterKind<1||filterWeek<1){host.message("Пән, топ, сабақ түрі мен аптаны таңдаңыз.");return;}
        JSONObject request=Ui.j("subject_id",subjectId,"group_id",groupId,"kind",KINDS.get(filterKind-1),"week",filterWeek,"mode","real");
        host.run(()->host.api.object("/gradebook/weekly","POST",request),result->{JSONObject selected=result.optJSONObject("assessment");int id=selected==null?0:selected.optInt("id");host.run(()->host.api.object("/gradebook?subject_id="+subjectId+"&group_id="+groupId+filterQuery(),"GET",null),fresh->{book=fresh;values.clear();original.clear();assessmentId=0;for(JSONObject assessment:Ui.list(fresh.optJSONArray("assessments")))if(assessment.optInt("id")==id)chooseAssessment(assessment);editorOpen=true;animateEditor=true;redrawSelection(true);});});
    }
    private String filterQuery(){return "&mode=real";}
    private boolean matchesAssessment(JSONObject a){return (filterKind==0||KINDS.get(filterKind-1).equals(Ui.s(a,"kind")))&&(filterWeek==0||a.optInt("week")==filterWeek);}
    private android.widget.TextView cell(LinearLayout row,String value,int width,boolean header){android.widget.TextView t=Ui.text(row,value);t.setTextSize(12);t.setMaxLines(2);t.setEllipsize(android.text.TextUtils.TruncateAt.END);t.setMinHeight(Ui.dp(host,48));t.setGravity(android.view.Gravity.CENTER_VERTICAL);t.setPadding(Ui.dp(host,8),4,4,4);t.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(host,width),Ui.dp(host,64)));t.setBackgroundColor(android.graphics.Color.parseColor(header?"#EDF2F8":"#FFFFFF"));if(header)t.setTypeface(null,android.graphics.Typeface.BOLD);return t;}
    private void weeklyTable(LinearLayout page){
        Ui.title(page,"Апталық журнал");
        Ui.text(page,Ui.list(book.optJSONArray("students")).size()+" студент").setContentDescription("Журнал студенттерінің саны");LinearLayout frame=Ui.row(page);frame.setContentDescription("Журнал кестесі");LinearLayout names=Ui.form(host);names.setPadding(0,0,0,0);frame.addView(names,new LinearLayout.LayoutParams(Ui.dp(host,150),-2));LinearLayout namesHeader=Ui.row(names);cell(namesHeader,"№",28,true);cell(namesHeader,"Студент",122,true);android.widget.HorizontalScrollView scroll=new android.widget.HorizontalScrollView(host);scroll.setHorizontalScrollBarEnabled(true);frame.addView(scroll,new LinearLayout.LayoutParams(0,-2,1));LinearLayout table=Ui.form(host);table.setPadding(0,0,0,0);scroll.addView(table);LinearLayout header=Ui.row(table);
        for(int w=1;w<=15;w++)weekHeader(header,w,80);
        scroll.post(()->scroll.scrollTo(Ui.dp(host,80*Math.max(0,filterWeek-2)),0));
        String[] keys={"tk1","rk1","r1","tk2","rk2","r2","exam","final"};String[] labels={"ТК1","РК1","Р1","ТК2","РК2","Р2","Емтихан","Қорытынды"};for(String l:labels)cell(header,l,90,true);
        int number=0;for(JSONObject student:Ui.list(book.optJSONArray("students"))){int uid=student.optInt("id");LinearLayout row=Ui.row(table);LinearLayout nameRow=Ui.row(names);cell(nameRow,String.valueOf(++number),28,false);android.widget.TextView studentCell=cell(nameRow,Ui.s(student,"full_name"),122,false);studentCell.setContentDescription("Журнал студенті · "+Ui.s(student,"full_name"));if(host.staff())studentCell.setOnClickListener(v->editComponents(student));
            for(int w=1;w<=15;w++){final int selectedWeek=w;JSONObject weekly=null;for(JSONObject st:Ui.list(book.optJSONArray(filterKind>0?"kind_weekly":"weekly")))if(st.optInt("student_id")==uid&&(filterKind==0||KINDS.get(filterKind-1).equals(Ui.s(st,"kind"))))for(JSONObject wk:Ui.list(st.optJSONArray("weeks")))if(wk.optInt("week")==w)weekly=wk;
                String text="—";boolean demo=false;if(weekly!=null){if(!weekly.isNull("average"))text=Rules.displayScore(weekly.optDouble("average"));else if(weekly.optInt("np_count")>0)text="НП";for(JSONObject detail:Ui.list(weekly.optJSONArray("assessments")))if(detail.optBoolean("is_demo"))demo=true;}android.widget.TextView c=cell(row,text,80,false);c.setContentDescription(Ui.s(student,"full_name")+", "+w+"-апта, "+text);markWeek(c,selectedWeek,false);c.setOnClickListener(v->selectWeek(selectedWeek));
            }
            JSONObject summary=null;for(JSONObject v:Ui.list(book.optJSONArray("summaries")))if(v.optInt("student_id")==uid)summary=v;for(String k:keys)cell(row,summary==null||summary.isNull(k)?"—":Rules.displayScore(summary.optDouble(k)),90,false);
        }
    }
    private String serverScore(JSONObject value,String field){return value==null||value.isNull(field)?"—":Rules.displayScore(value.optDouble(field));}
    private void studentWeeklyTable(LinearLayout page){
        int uid=host.user.optInt("id");Ui.title(page,"Апталық журнал");
        LinearLayout frame=Ui.row(page),names=Ui.form(host);names.setPadding(0,0,0,0);frame.addView(names,new LinearLayout.LayoutParams(Ui.dp(host,112),-2));cell(Ui.row(names),"Сабақ түрі",112,true);
        android.widget.HorizontalScrollView scroll=new android.widget.HorizontalScrollView(host);frame.addView(scroll,new LinearLayout.LayoutParams(0,-2,1));LinearLayout table=Ui.form(host);table.setPadding(0,0,0,0);scroll.addView(table);LinearLayout header=Ui.row(table);
        for(int week=1;week<=15;week++)weekHeader(header,week,72);cell(header,"1–7 орташа",104,true);cell(header,"8–15 орташа",104,true);
        scroll.post(()->scroll.scrollTo(Ui.dp(host,72*Math.max(0,filterWeek-2)),0));
        for(String kind:KINDS){JSONObject category=null;for(JSONObject item:Ui.list(book.optJSONArray("kind_weekly")))if(item.optInt("student_id")==uid&&kind.equals(Ui.s(item,"kind")))category=item;
            String label="lab".equals(kind)?"Зертхана":Ui.kind(kind);android.widget.TextView name=cell(Ui.row(names),label,112,false);name.setContentDescription("Журнал түрі · "+label);LinearLayout row=Ui.row(table);
            for(int week=1;week<=15;week++){final int chosenWeek=week;JSONObject value=null;if(category!=null)for(JSONObject item:Ui.list(category.optJSONArray("weeks")))if(item.optInt("week")==week)value=item;
                String score=serverScore(value,"average");if(value!=null&&value.isNull("average")&&value.optInt("np_count")>0)score="НП";android.widget.TextView grade=cell(row,score,72,false);grade.setContentDescription(label+" · "+week+"-апта · "+score);markWeek(grade,chosenWeek,false);grade.setOnClickListener(view->{filterWeek=chosenWeek;redrawSelection();weekDetails(uid,chosenWeek,kind);});
            }
            cell(row,serverScore(category,"period1_average"),104,false);cell(row,serverScore(category,"period2_average"),104,false);
        }
        JSONObject summary=null;for(JSONObject item:Ui.list(book.optJSONArray("summaries")))if(item.optInt("student_id")==uid)summary=item;
        LinearLayout metrics=Ui.card(page);Ui.title(metrics,"Пән қорытындылары");String[] keys={"tk1","rk1","r1","tk2","rk2","r2","exam","final"};String[] labels={"ТК1","РК1","Р1","ТК2","РК2","Р2","Емтихан","Қорытынды"};
        for(int i=0;i<keys.length;i+=2){LinearLayout row=Ui.row(metrics);for(int n=i;n<Math.min(i+2,keys.length);n++){android.widget.TextView value=Ui.text(row,labels[n]+"\n"+serverScore(summary,keys[n]));value.setTextSize(17);value.setTextColor(host.getColor(R.color.ink));value.setContentDescription(labels[n]+" · "+serverScore(summary,keys[n]));}}
    }
    private void weekDetails(int uid,int week){weekDetails(uid,week,null);}
    private void weekDetails(int uid,int week,String selectedKind){
        LinearLayout form=Ui.form(host);final AlertDialog[] dialog={null};boolean found=false;
        for(JSONObject a:Ui.list(book.optJSONArray("assessments"))){if(a.optInt("week")!=week||(selectedKind!=null&&!selectedKind.equals(Ui.s(a,"kind"))))continue;found=true;String value=grade(a.optInt("id"),uid);boolean demo=false;for(JSONObject e:Ui.list(book.optJSONArray("entries")))if(e.optInt("assessment_id")==a.optInt("id")&&e.optInt("student_id")==uid)demo=e.optBoolean("is_demo")||e.optInt("is_demo")==1;Ui.title(form,Ui.s(a,"title"));Ui.text(form,Ui.kind(Ui.s(a,"kind"))+" · "+(value.isEmpty()?"Баға жоқ":value.replace("NP","НП")));
            if(host.staff()){EditText input=Ui.field(form,"Баға: 0–100 / НП / бос",value,false);input.setContentDescription(Ui.s(a,"title")+" · Баға");Ui.secondary(form,"Осы студенттің өзгерісін қарау",()->{String next=value(input);if(!Rules.validGrade(next)){Ui.error(input,"0–100, НП немесе бос");return;}transition(()->{chooseAssessment(a);values.put(uid,next);editorOpen=true;dialog[0].dismiss();journal();previewGrades();});}).setContentDescription(Ui.s(a,"title")+" · Өзгерісті қарау");Ui.secondary(form,"Топ бағаларын өңдеу",()->transition(()->{chooseAssessment(a);editorOpen=true;dialog[0].dismiss();journal();}));}
        }
        if(!found)Ui.text(form,"Осы аптада бағалау жоқ.");dialog[0]=new AlertDialog.Builder(host).setTitle(week+"-апта · жұмыстар").setView(Ui.scroll(form)).setPositiveButton("Жабу",null).create();dialog[0].show();
    }
    private void editComponents(JSONObject student){int uid=student.optInt("id");JSONObject current=null;for(JSONObject item:Ui.list(book.optJSONArray("summaries")))if(item.optInt("student_id")==uid)current=item;final JSONObject before=current;LinearLayout form=Ui.form(host);Ui.text(form,"РК және емтихан · бос мән жоқ баға ретінде сақталады. Рейтинг ережесі расталмайынша қорытынды есептелмейді.");String[] keys={"rk1","rk2","exam"};String[] names={"РК1","РК2","Емтихан"};EditText[] inputs=new EditText[3];for(int i=0;i<3;i++)inputs[i]=Ui.field(form,names[i],before==null?"":Ui.s(before,keys[i]),false);final AlertDialog[] dialog={null};dialog[0]=Ui.dialog(host,Ui.s(student,"full_name"),form,"Өзгерістерді қарау",()->{JSONObject body=Ui.j("subject_id",subjectId,"group_id",groupId,"student_id",uid,"version",before==null?0:before.optInt("component_version"));StringBuilder changes=new StringBuilder();for(int i=0;i<3;i++){String value=value(inputs[i]);if(!Rules.validGrade(value)||"NP".equals(Rules.canonicalGrade(value))){Ui.error(inputs[i],"0–100 немесе бос");return;}String old=before==null?"":Ui.s(before,keys[i]);String next=Rules.canonicalGrade(value);try{body.put(keys[i],next==null?JSONObject.NULL:Integer.parseInt(next));}catch(Exception error){throw new IllegalArgumentException(error);}if(!old.equals(value))changes.append(names[i]).append(": ").append(old.isEmpty()?"Бос":old).append(" → ").append(value.isEmpty()?"Бос":value).append("\n");}if(changes.length()==0){host.message("Өзгерістер жоқ");return;}host.confirm("Өзгерген ұяшықтар",changes.toString(),()->host.run(()->host.api.object("/gradebook/components","PUT",body),result->{dialog[0].dismiss();clearBook();journal();}));});}
    private void previewGrades(){if(!hasDraft()){host.message("Өзгерістер жоқ");return;}LinearLayout form=Ui.form(host);for(JSONObject student:Ui.list(book.optJSONArray("students"))){int uid=student.optInt("id");String next=values.getOrDefault(uid,"");if(!Rules.validGrade(next)){host.message("Баға 0–100 немесе НП болуы керек");return;}String before=original.getOrDefault(uid,"");if(!next.equals(before))Ui.text(form,Ui.s(student,"full_name")+": "+(before.isEmpty()?"Бос":before)+" → "+(next.isEmpty()?"Бос":next));}final AlertDialog[] dialog={null};dialog[0]=Ui.dialog(host,"Өзгерген ұяшықтар",form,"Сақтауды растау",()->{dialog[0].dismiss();saveGrades();});}
    private String grade(int aid,int uid) {for(JSONObject e:Ui.list(book.optJSONArray("entries")))if(e.optInt("assessment_id")==aid&&e.optInt("student_id")==uid)return Ui.s(e,"value");return "";}
    private String average(int uid) {for(JSONObject a:Ui.list(book.optJSONArray("averages")))if(a.optInt("student_id")==uid)return a.isNull("average")?"—":Rules.displayScore(a.optDouble("average"));return "—";}
    private void chooseAssessment(JSONObject a) {assessmentId=a.optInt("id");version=a.optInt("version",1);values.clear();for(JSONObject s:Ui.list(book.optJSONArray("students")))values.put(s.optInt("id"),grade(assessmentId,s.optInt("id")));original.clear();original.putAll(values);conflict=false;bulk="";}
    private void saveGrades(){
        if(host.busy()||!host.staff())return;
        if(conflict){host.message("Алдымен сервердегі бағаларды салыстырыңыз.");return;}
        JSONArray entries=new JSONArray();Map<Integer,String> sent=new LinkedHashMap<>();
        for(Map.Entry<Integer,String> e:values.entrySet()){
            if(!Rules.validGrade(e.getValue())){host.message("Баға 0–100 немесе НП болуы керек.");return;}
            String canonical=Rules.canonicalGrade(e.getValue());sent.put(e.getKey(),e.getValue());entries.put(Ui.j("student_id",e.getKey(),"value",canonical==null?JSONObject.NULL:canonical));
        }
        int aid=assessmentId;JSONObject body=Ui.j("version",version,"entries",entries);
        host.run(()->{try{return host.api.object("/assessments/"+aid+"/grades","PUT",body);}catch(Api.Error e){if(e.status==409)return Ui.j("conflict",true);throw e;}},result->{
            if(result.optBoolean("conflict")){conflict=true;journal();return;}
            version=result.optInt("version",version+1);original.clear();original.putAll(sent);host.message("Топ бағалары сақталды");
            host.run(()->host.api.object("/gradebook?subject_id="+subjectId+"&group_id="+groupId+filterQuery(),"GET",null),data->{book=data;journal();});
        });
    }
    private void reviewConflict(){
        if(host.busy())return;
        host.run(()->host.api.object("/gradebook?subject_id="+subjectId+"&group_id="+groupId+filterQuery(),"GET",null),fresh->{
            JSONObject assessment=null;for(JSONObject a:Ui.list(fresh.optJSONArray("assessments")))if(a.optInt("id")==assessmentId)assessment=a;
            if(assessment==null){host.message("Бағалау жойылған. Енгізілген мәндер сақталды; оларды көшіріп, журналды жаңартыңыз.");return;}
            int nextVersion=assessment.optInt("version");LinearLayout form=Ui.form(host);
            for(JSONObject student:Ui.list(fresh.optJSONArray("students"))){int uid=student.optInt("id");String server="";for(JSONObject e:Ui.list(fresh.optJSONArray("entries")))if(e.optInt("assessment_id")==assessmentId&&e.optInt("student_id")==uid)server=Ui.s(e,"value");Ui.text(form,Ui.s(student,"full_name")+"\nСервер: "+server+" · Сіз енгізген: "+values.getOrDefault(uid,""));}
            final AlertDialog[] dialog={null};dialog[0]=Ui.dialog(host,"Бағаларды салыстыру",form,"Енгізілген бағалармен жалғастыру",()->{version=nextVersion;book=fresh;conflict=false;Map<Integer,String> retained=new LinkedHashMap<>();for(JSONObject s:Ui.list(fresh.optJSONArray("students"))){int uid=s.optInt("id");retained.put(uid,values.getOrDefault(uid,grade(assessmentId,uid)));}values.clear();values.putAll(retained);dialog[0].dismiss();journal();});
        });
    }
    private void createAssessment(){
        host.run(()->host.api.allMaterials(),result->{
            if(result.offline){host.message("Бағалау үшін серверге қосылыңыз.");return;}
            List<JSONObject> tasks=new ArrayList<>();List<String> labels=new ArrayList<>();
            for(JSONObject m:Ui.list(result.rows))if(m.optInt("subject_id")==subjectId&&Arrays.asList("lecture","lab","sro").contains(Ui.s(m,"kind"))&&(Ui.intList(m.optJSONArray("group_ids")).isEmpty()||Ui.intList(m.optJSONArray("group_ids")).contains(groupId))){tasks.add(m);labels.add(Ui.s(m,"title")+" · "+Ui.kind(Ui.s(m,"kind")));}
            if(tasks.isEmpty()){host.message("Бұл пән мен топқа дәріс материалы, зертхана немесе СРО тапсырмасын қосыңыз.");return;}
            LinearLayout form=Ui.form(host);android.widget.Spinner task=Ui.spinner(form,"Дәріс / тапсырма",labels,0,null);List<String> weeks=new ArrayList<>();for(int w=1;w<=15;w++)weeks.add(w+"-апта");android.widget.Spinner assessmentWeek=Ui.spinner(form,"Апта (жалпы материал үшін)",weeks,Math.max(0,filterWeek-1),null);Ui.text(form,"Материалда апта көрсетілсе, сол апта қолданылады.");EditText date=dateField(form,"Күні",Ui.today());
            final AlertDialog[] dialog={null};dialog[0]=Ui.dialog(host,"Тапсырманы бағалау",form,"Қосу",()->{
                if(host.busy())return;if(!Rules.validDate(value(date))){Ui.error(date,"Күнді тексеріңіз");return;}
                JSONObject body=Ui.j("material_id",tasks.get(task.getSelectedItemPosition()).optInt("id"),"group_id",groupId,"date",value(date),"week",assessmentWeek.getSelectedItemPosition()+1);
                host.run(()->host.api.object("/assessments","POST",body),r->{dialog[0].dismiss();clearBook();journal();});
            });
        });
    }
    private void kindChoice(LinearLayout form,String[] kind){List<String> labels=new ArrayList<>();for(String k:KINDS)labels.add(Ui.kind(k));Ui.spinner(form,"Сабақ түрі",labels,Math.max(0,KINDS.indexOf(kind[0])),i->kind[0]=KINDS.get(i));}
    private EditText dateField(LinearLayout form,String label,String initial){EditText f=Ui.field(form,label+" (YYYY-MM-DD)",initial,false);Ui.secondary(form,"Күнді таңдау",()->{LocalDate day;try{day=LocalDate.parse(value(f));}catch(Exception e){day=LocalDate.parse(Ui.today());}new DatePickerDialog(host,(v,y,m,d)->f.setText(LocalDate.of(y,m+1,d).toString()),day.getYear(),day.getMonthValue()-1,day.getDayOfMonth()).show();});return f;}
    private EditText timeField(LinearLayout form,String label,String initial){EditText f=Ui.field(form,label,initial,false);Ui.secondary(form,label+" — таңдау",()->{LocalTime t;try{t=LocalTime.parse(value(f));}catch(Exception e){t=LocalTime.of(9,0);}new TimePickerDialog(host,(v,h,m)->f.setText(String.format(Locale.ROOT,"%02d:%02d",h,m)),t.getHour(),t.getMinute(),true).show();});return f;}
    private static final Locale KK = Locale.forLanguageTag("kk-KZ");
    private String dateLabel(LocalDate date, String pattern) {
        return date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, KK));
    }
    public void schedule() {
        LinearLayout page = host.page("Күнтізбе", "");
        LinearLayout card = Ui.card(page);
        LinearLayout modes = Ui.row(card);
        if(monthView) {
            Ui.button(modes,"Айлық",()->{});
            Ui.secondary(modes,"Апталық",()->{monthView=false; schedule();});
        } else {
            Ui.secondary(modes,"Айлық",()->{monthView=true; schedule();});
            Ui.button(modes,"Апталық",()->{});
        }
        LocalDate start = monthView ? selectedDay.withDayOfMonth(1) : weekStart(selectedDay);
        LocalDate end = monthView ? start.plusMonths(1).minusDays(1) : start.plusDays(6);
        android.widget.TextView period = Ui.title(card, monthView ? dateLabel(start,"LLLL yyyy") : dateLabel(start,"d MMM") + " — " + dateLabel(end,"d MMM yyyy"));
        period.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.nav_calendar,0);
        period.setFocusable(true);
        period.setContentDescription(period.getText() + " · Күнді таңдау");
        period.setOnClickListener(view -> new DatePickerDialog(host,(picker,y,m,d)->{
            selectedDay=LocalDate.of(y,m+1,d);
            schedule();
        },selectedDay.getYear(),selectedDay.getMonthValue()-1,selectedDay.getDayOfMonth()).show());
        LinearLayout controls = Ui.row(card);
        Ui.secondary(controls,"‹",()->movePeriod(-1)).setContentDescription(monthView?"Алдыңғы ай":"Алдыңғы апта");
        Ui.secondary(controls,"Бүгін",()->{selectedDay=LocalDate.parse(Ui.today());schedule();});
        Ui.secondary(controls,"›",()->movePeriod(1)).setContentDescription(monthView?"Келесі ай":"Келесі апта");
        LinearLayout grid = Ui.form(host);
        card.addView(grid);
        LinearLayout detail = Ui.form(host);
        page.addView(detail);
        loadingDetail=detail;
        Ui.text(detail,"Кесте жүктелуде…");
        String path = "/schedule?from_date="+start+"&to_date="+end;
        host.run(()->host.api.array(path), result -> {
            loadingDetail=null;
            Map<String,List<JSONObject>> days = new LinkedHashMap<>();
            for(JSONObject lesson : Ui.list(result)) {
                days.computeIfAbsent(Ui.s(lesson,"date"), key -> new ArrayList<>()).add(lesson);
            }
            for(List<JSONObject> lessons : days.values())
                lessons.sort(java.util.Comparator.comparing(lesson -> Ui.s(lesson,"start_time")));
            drawCalendar(grid,detail,start,end,days);
        });
    }
    public void loadFailed() {
        if(loadingDetail==null || !loadingDetail.isAttachedToWindow()) return;
        loadingDetail.removeAllViews();
        Ui.text(loadingDetail,"Кестені жүктеу мүмкін болмады.");
        Ui.secondary(loadingDetail,"Қайталау",this::schedule);
        loadingDetail=null;
    }
    private void movePeriod(int step) {
        selectedDay = monthView ? selectedDay.plusMonths(step) : selectedDay.plusWeeks(step);
        schedule();
    }
    private void drawCalendar(LinearLayout grid, LinearLayout detail, LocalDate start, LocalDate end, Map<String,List<JSONObject>> days) {
        grid.removeAllViews();
        LinearLayout headers = Ui.row(grid);
        for(String name : Arrays.asList("Дс","Сс","Ср","Бс","Жм","Сб","Жс")) {
            android.widget.TextView label = Ui.text(headers,name);
            label.setGravity(android.view.Gravity.CENTER);
            label.setTextSize(12);
        }
        for(LocalDate week=weekStart(start); !week.isAfter(end); week=week.plusWeeks(1)) {
            LinearLayout row=Ui.row(grid);
            for(int i=0;i<7;i++) {
                LocalDate date=week.plusDays(i);
                android.widget.TextView cell = new android.widget.TextView(host);
                row.addView(cell,new LinearLayout.LayoutParams(0,Ui.dp(host,48),1));
                if(date.isBefore(start)||date.isAfter(end)) continue;
                boolean selected=date.equals(selectedDay);
                boolean marked=days.containsKey(date.toString());
                cell.setGravity(android.view.Gravity.CENTER);
                cell.setTextSize(14);
                cell.setText(date.getDayOfMonth() + (marked?"\n●":""));
                cell.setTextColor(host.getColor(selected?android.R.color.white:R.color.ink));
                if(selected) cell.setBackgroundResource(R.drawable.bg_primary);
                else if(marked) cell.setBackgroundResource(R.drawable.bg_pill);
                cell.setSelected(selected);
                cell.setFocusable(true);
                cell.setContentDescription(date + (marked?" · Сабақ бар":" · Сабақ жоқ"));
                cell.setOnClickListener(v->{selectedDay=date; drawCalendar(grid,detail,start,end,days);});
            }
        }
        detail.removeAllViews();
        Ui.title(detail,dateLabel(selectedDay,"d MMMM · EEEE"));
        if(host.admin()) Ui.secondary(detail,"+ Сабақ қосу",this::addLesson);
        List<JSONObject> lessons = days.get(selectedDay.toString());
        if(lessons==null) {Ui.text(detail,"Бұл күні сабақ жоқ.");return;}
        for(JSONObject lesson : lessons) lessonCard(detail,lesson);
    }
    public void addLesson() { openLesson(null); }
    private void lessonCard(LinearLayout parent, JSONObject lesson) {
        LinearLayout card=Ui.card(parent);
        String kind=Ui.s(lesson,"kind");
        android.widget.TextView badge=Ui.badge(card,Ui.kind(kind)+"  ·  "+Ui.s(lesson,"start_time")+" — "+Ui.s(lesson,"end_time"));
        badge.setTextColor(android.graphics.Color.parseColor("lab".equals(kind)?"#126153":"sro".equals(kind)?"#854213":"#4441A6"));
        Ui.title(card,Ui.s(lesson,"subject_name"));
        Ui.text(card,Ui.s(lesson,"teacher_name"));
        Ui.text(card,Ui.s(lesson,"group_name")+"  ·  Аудитория "+Ui.s(lesson,"room"));
        Ui.text(card,lesson.optInt("week")+"-апта  ·  "+Ui.sourceLabel(Ui.s(lesson,"source")));
        if(host.admin()) {
            LinearLayout actions=Ui.row(card);
            Ui.secondary(actions,"Өңдеу",()->openLesson(lesson));
            Ui.secondary(actions,"Жою",()->host.confirm("Сабақты жою",Ui.s(lesson,"subject_name")+" · "+selectedDay,
                    ()->host.run(()->host.api.object("/schedule/"+lesson.optInt("id"),"DELETE",null),ignored->schedule())));
        }
    }
    private void openLesson(JSONObject lesson){if(!host.admin()||host.busy())return;host.run(()->host.api.array("/admin/users"),users->lessonEditor(lesson,users));}
    private void lessonEditor(JSONObject lesson,JSONArray users){
        List<JSONObject> subjects=Ui.list(host.subjects);if(subjects.isEmpty()){host.message("Алдымен пән қосыңыз.");return;}
        LinearLayout form=Ui.form(host);int[] sid={lesson==null?first(subjects):lesson.optInt("subject_id")};int[] gid={lesson==null?0:lesson.optInt("group_id")};int[] tid={lesson==null?0:lesson.optInt("teacher_id")};
        String[] kind={lesson==null?"lecture":Ui.s(lesson,"kind")};List<String> scheduleKinds=new ArrayList<>(Arrays.asList("lecture","lab","sro","exam"));if(!scheduleKinds.contains(kind[0]))scheduleKinds.add(kind[0]);
        java.util.LinkedHashSet<Integer> lectureGroups=new java.util.LinkedHashSet<>(lesson==null?new ArrayList<>():Ui.intList(lesson.optJSONArray("group_ids")));
        if(lectureGroups.isEmpty()&&gid[0]!=0)lectureGroups.add(gid[0]);
        LinearLayout scoped=Ui.form(host);
        Runnable scope=()->{
            scoped.removeAllViews();JSONObject subject=host.subject(sid[0]);List<JSONObject> gs=groupsFor(subject);List<JSONObject> ts=new ArrayList<>();
            List<Integer> teachers=Ui.intList(subject==null?new JSONArray():subject.optJSONArray("teacher_ids"));
            for(JSONObject user:Ui.list(users))if(teachers.contains(user.optInt("id"))&&"teacher".equals(Ui.s(user,"role"))&&user.optBoolean("active")&&user.optBoolean("approved"))ts.add(user);
            List<Integer> allowedGroups=new ArrayList<>();for(JSONObject group:gs)allowedGroups.add(group.optInt("id"));
            if(!allowedGroups.contains(gid[0]))gid[0]=first(gs);
            boolean teacherFound=false;for(JSONObject teacher:ts)if(teacher.optInt("id")==tid[0])teacherFound=true;if(!teacherFound)tid[0]=first(ts);
            lectureGroups.retainAll(allowedGroups);if(lectureGroups.isEmpty()&&gid[0]!=0)lectureGroups.add(gid[0]);
            if("lecture".equals(kind[0])){
                Ui.title(scoped,"Дәріске қатысатын топтар");Ui.text(scoped,"Бір дәріс бірнеше топқа ортақ болуы мүмкін. Кемінде бір топ таңдаңыз.");
                for(JSONObject group:gs){int id=group.optInt("id");android.widget.CheckBox box=Ui.check(scoped,Ui.s(group,"name"),lectureGroups.contains(id));box.setContentDescription("Дәріс тобы · "+Ui.s(group,"name"));box.setOnCheckedChangeListener((view,checked)->{if(checked)lectureGroups.add(id);else lectureGroups.remove(id);});}
                if(gs.isEmpty())Ui.text(scoped,"Пәнге тіркелген топ жоқ.");
            }else choice(scoped,"Топ / ішкі топ",gs,gid[0],id->gid[0]=id);
            choice(scoped,"Оқытушы",ts,tid[0],id->tid[0]=id);
        };
        choice(form,"Пән",subjects,sid[0],id->{sid[0]=id;gid[0]=tid[0]=0;lectureGroups.clear();scope.run();});
        List<String> kindLabels=new ArrayList<>();for(String value:scheduleKinds)kindLabels.add("exam".equals(value)?"Емтихан":Ui.kind(value));
        Ui.spinner(form,"Сабақ түрі",kindLabels,Math.max(0,scheduleKinds.indexOf(kind[0])),i->{kind[0]=scheduleKinds.get(i);scope.run();});
        form.addView(scoped);scope.run();
        EditText date=dateField(form,"Күні",lesson==null?selectedDay.toString():Ui.s(lesson,"date"));
        EditText start=timeField(form,"Басталуы",lesson==null?"09:00":Ui.s(lesson,"start_time"));EditText end=timeField(form,"Аяқталуы",lesson==null?"09:50":Ui.s(lesson,"end_time"));EditText room=Ui.field(form,"Аудитория / онлайн бөлме",lesson==null?"":Ui.s(lesson,"room"),false);EditText week=Ui.field(form,"Оқу аптасы (1–15)",lesson==null?"1":String.valueOf(lesson.optInt("week")),false);
        EditText repeat=lesson==null?Ui.field(form,"Қатарынан неше апта? (1–15)","1",false):null;
        Ui.text(form,lesson==null?"Апта сайын осы күн мен уақытта. Соңғы оқу аптасы 15-тен аспайды.":"Өзгеріс тек осы күнгі сабаққа қолданылады.");
        Ui.text(form,"Оқытушы, топ немесе аудитория бос болмаса, сервер сақтауды тоқтатады.");
        final AlertDialog[] dialog={null};dialog[0]=Ui.dialog(host,lesson==null?"Жаңа сабақ":"Сабақты өңдеу",form,"Сақтау",()->{
            if(host.busy())return;
            List<Integer> allowed=new ArrayList<>();for(JSONObject group:groupsFor(host.subject(sid[0])))allowed.add(group.optInt("id"));
            List<Integer> selectedGroups;
            try{selectedGroups=Rules.scheduleGroups(kind[0],"lecture".equals(kind[0])?new ArrayList<>(lectureGroups):Arrays.asList(gid[0]),allowed);}catch(IllegalArgumentException error){host.message("Пәнге тіркелген топты таңдаңыз. Зертхана / СРО тек бір топпен өтеді.");return;}
            gid[0]=selectedGroups.get(0);
            if(sid[0]==0||gid[0]==0||tid[0]==0){host.message("Пәнге тіркелген топ пен оқытушы қажет.");return;}
            if(!Rules.validDate(value(date))){Ui.error(date,"Күнді тексеріңіз");return;}
            String clock="(?:[01][0-9]|2[0-3]):[0-5][0-9]";
            if(!value(start).matches(clock)){Ui.error(start,"HH:MM");return;}if(!value(end).matches(clock)||value(start).compareTo(value(end))>=0){Ui.error(end,"Аяқталуы басталуынан кейін болуы керек");return;}
            if(value(room).isEmpty()){Ui.error(room,"Аудиторияны енгізіңіз");return;}int w=integer(week),r=repeat==null?1:integer(repeat);if(w<1||w>15){Ui.error(week,"1–15");return;}if(r<1||r>15||w+r-1>15){Ui.error(repeat,"Соңғы апта 15-тен аспауы керек");return;}
            JSONObject body=Ui.j("subject_id",sid[0],"group_id",gid[0],"teacher_id",tid[0],"date",value(date),"start_time",value(start),"end_time",value(end),"room",value(room),"kind",kind[0],"week",w);
            if(lesson==null)body=Ui.j("subject_id",sid[0],"group_id",gid[0],"teacher_id",tid[0],"date",value(date),"start_time",value(start),"end_time",value(end),"room",value(room),"kind",kind[0],"week",w,"repeat_weeks",r);
            try{body.put("group_ids",new JSONArray(selectedGroups));}catch(org.json.JSONException error){throw new IllegalArgumentException(error);}
            JSONObject payload=body;String path=lesson==null?"/schedule":"/schedule/"+lesson.optInt("id");String method=lesson==null?"POST":"PATCH";
            host.run(()->host.api.request(path,method,payload,true),result->{dialog[0].dismiss();selectedDay=LocalDate.parse(value(date));schedule();});
        });
    }
}
