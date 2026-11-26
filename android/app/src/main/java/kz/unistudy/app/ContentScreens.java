package kz.unistudy.app;

import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.function.Consumer;

/** Native XML-backed material, assignment and offline screens. */
public final class ContentScreens {
    private final MainActivity a;
    private int subjectId, week, kindIndex;
    private boolean assignments, drafts, offline, loading;
    private String search="";
    private JSONArray items=new JSONArray();
    private LinearLayout materialResults;
    private EditText searchField;
    private Draft editor;
    private Answer answer;
    private final android.os.Handler deadlineHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private static final List<String> KINDS=Arrays.asList("lecture","sro","lab","note","guide","exam");
    private static final class Draft {
        int id, subject; String title="", description="", week="", kind="lecture", section="resource", deadline="";
        boolean published, dirty; List<Integer> groups=new ArrayList<>();
        JSONArray files=new JSONArray(); final List<Uri> pending=new ArrayList<>();
    }
    private static final class Answer {
        JSONObject material, own; JSONArray rows=new JSONArray(); String text="", saved=""; boolean initialized; long received;
        final List<Uri> pending=new ArrayList<>();
    }
    public ContentScreens(MainActivity activity){a=activity;}
    public void selectSubject(int id){if(!hasDraft())discardDraft();subjectId=id;week=0;kindIndex=0;search="";drafts=false;items=new JSONArray();}
    private void filterChanged(){if(materialResults!=null)renderItems(materialResults);}
    public boolean hasDraft(){return editor!=null&&(editor.dirty||!editor.pending.isEmpty())||answer!=null&&(!answer.text.equals(answer.saved)||!answer.pending.isEmpty());}
    public void discardDraft(){deadlineHandler.removeCallbacksAndMessages(null);editor=null;answer=null;materialResults=null;searchField=null;}
    public void reset(){discardDraft();subjectId=0;week=0;kindIndex=0;search="";drafts=false;items=new JSONArray();}
    private static List<JSONObject> records(JSONArray array){return array==null?Collections.emptyList():Ui.list(array);}
    private void watch(EditText view,Consumer<String> update){view.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){} public void onTextChanged(CharSequence s,int start,int before,int count){update.accept(s.toString());}public void afterTextChanged(Editable e){}});}
    private void leave(Runnable next){if(a.busy())return;if(hasDraft())a.confirm("Сақталмаған өзгерістер","Өзгерістерді алып тастап шығасыз ба?",()->{discardDraft();next.run();});else{discardDraft();next.run();}}
    public void materials(boolean assignmentSection){
        if(assignments!=assignmentSection)kindIndex=0; assignments=assignmentSection;
        if(editor!=null){renderEditor();return;}
        if(answer!=null){renderAnswer();return;}
        List<JSONObject> subjects=records(a.subjects);
        if(subjects.isEmpty()){a.page(assignments?"Тапсырмалар":"Материалдар","Қолжетімді пәндер жоқ");return;}
        if(subjects.stream().noneMatch(s->s.optInt("id")==subjectId))subjectId=0;
        items=new JSONArray();offline=false;loading=true;
        renderMaterials();
        a.run(a.api::allMaterials,result->{items=result.rows;offline=result.offline;loading=false;filterChanged();});
    }
    public void focusSearch(){
        if(searchField==null || !searchField.isShown())return;
        searchField.requestFocus();
        android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if(keyboard!=null)keyboard.showSoftInput(searchField,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }
    public void startNewMaterial(){
        if(a.staff() && !records(a.subjects).isEmpty())leave(()->edit(null));
    }
    private List<String> sectionKinds(){return assignments?Arrays.asList("lab","sro"):Arrays.asList("lecture","note","guide","exam");}
    private List<String> kindLabels(){
        List<String> labels=new ArrayList<>();
        for(String kind:sectionKinds())labels.add(Ui.kind(kind));
        return labels;
    }
    private void renderMaterials(){
        LinearLayout p=a.page(assignments?"Тапсырмалар":"Материалдар","");
        EditText query=Ui.field(p,"Іздеу",search,false);query.setHint("Материал немесе файл");query.setMinHeight(Ui.dp(a,48));searchField=query;
        List<JSONObject> subjects=records(a.subjects);
        List<String> labels=new ArrayList<>();labels.add("Барлық пәндер");int selected=0;
        for(int i=0;i<subjects.size();i++){labels.add(Ui.s(subjects.get(i),"name"));if(subjects.get(i).optInt("id")==subjectId)selected=i+1;}
        Ui.spinner(p,"Пән",labels,selected,i->{subjectId=i==0?0:subjects.get(i-1).optInt("id");materials(assignments);});
        if(subjectId!=0){
            JSONObject subject=a.subject(subjectId);
            Ui.text(p,Ui.s(subject,"code")+" · "+Ui.s(subject,"teacher_name"));
            a.subjectLinks(p,subject);
        }
        List<String> weeks=new ArrayList<>(Arrays.asList("Барлық апталар","Жалпы материалдар"));
        for(int i=1;i<=15;i++)weeks.add(i+"-апта");
        LinearLayout filters=Ui.row(p);
        Ui.spinner(filters,"Оқу аптасы",weeks,week<0?1:week==0?0:week+1,i->{week=i==0?0:i==1?-1:i-1;filterChanged();});
        List<String> kinds=kindLabels();kinds.add(0,"Барлығы");
        Ui.spinner(filters,"Түрі",kinds,kindIndex,i->{kindIndex=i;filterChanged();});
        if(a.staff()){CheckBox c=Ui.check(p,"Тек жарияланбаған жобалар",drafts);c.setOnCheckedChangeListener((v,b)->{drafts=b;filterChanged();});}
        LinearLayout tools=Ui.row(p);if(a.staff())Ui.button(tools,assignments?"+ Тапсырма":"+ Материал",()->edit(null));Ui.secondary(tools,"Жаңарту",()->materials(assignments));
        LinearLayout results=Ui.form(a);results.setPadding(0,0,0,0);p.addView(results);materialResults=results;
        watch(query,value->{search=value;renderItems(results);});renderItems(results);
    }
    private void renderItems(LinearLayout p){
        p.removeAllViews();int count=0;
        TextView countLabel=Ui.text(p,"Нәтижелер ізделуде…");
        if(offline)Ui.text(p,"Офлайн · соңғы сақталған материалдар");
        String query=android.icu.lang.UCharacter.foldCase(search.trim(),true);
        Set<Integer> permittedSubjects=new HashSet<>();
        for(JSONObject subject:records(a.subjects))permittedSubjects.add(subject.optInt("id"));
        for(JSONObject m:records(items)){
            String section=Arrays.asList("lab","sro").contains(Ui.s(m,"kind"))?"assignment":"resource";
            if(assignments != "assignment".equals(section)||kindIndex>0&&!sectionKinds().get(kindIndex-1).equals(Ui.s(m,"kind")))continue;
            if(!permittedSubjects.contains(m.optInt("subject_id")))continue;
            if(subjectId!=0 && m.optInt("subject_id")!=subjectId)continue;
            if(drafts==m.optBoolean("published"))continue;
            if(week<0 && !m.isNull("week") || week>0 && m.optInt("week")!=week)continue;
            if(!matches(m,query))continue;
            count++;LinearLayout card=Ui.compactCard(p);
            String when=m.isNull("week")?"Жалпы материалдар":m.optInt("week")+"-апта";
            Ui.categoryBadge(card,Ui.s(m,"kind"),when+(m.optBoolean("published")?"":" · Жоба"));
            TextView subjectLabel=Ui.text(card,Ui.s(m,"subject_name"));subjectLabel.setTextSize(12);subjectLabel.setMaxLines(1);subjectLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView title=Ui.title(card,Ui.s(m,"title"));title.setTextSize(17);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            long bytes=0;for(JSONObject f:records(m.optJSONArray("files")))bytes+=f.optLong("size");
            Set<String> formats=new LinkedHashSet<>();for(JSONObject f:records(m.optJSONArray("files"))){String name=Ui.s(f,"name");int dot=name.lastIndexOf('.');String format=dot>=0?name.substring(dot+1).toUpperCase(Locale.ROOT):"Файл";formats.add((format.equals("PDF")?"▤ ":format.matches("DOCX?")?"▣ ":format.matches("PPTX?")?"▥ ":format.matches("PNG|JPG|JPEG")?"▧ ":"≡ ")+format);}
            Ui.text(card,String.join(" · ",formats)+(formats.isEmpty()?"":" · ")+records(m.optJSONArray("files")).size()+" тіркеме · "+Ui.size(bytes));
            LinearLayout actions=Ui.row(card);Ui.button(actions,"Ашу",()->materialDetail(m));
            Ui.secondary(actions,"Жүктеу",()->downloadMaterial(m));
            if(!Ui.s(m,"deadline").isEmpty())Ui.text(card,"◷ Мерзімі: "+Ui.deadline(Ui.s(m,"deadline")));
            if("assignment".equals(section)&&!a.staff())Ui.badge(card,Ui.status(Ui.s(m,"student_status")));
            if(a.staff()){
                Button more=Ui.secondary(actions,"⋮",()->{});more.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a,48),Ui.dp(a,48)));more.setPadding(0,0,0,0);more.setContentDescription("Материал мәзірі");
                more.setOnClickListener(v->{PopupMenu menu=new PopupMenu(a,more);menu.getMenu().add("Өңдеу").setOnMenuItemClickListener(item->{edit(m);return true;});menu.getMenu().add("Жою").setOnMenuItemClickListener(item->{a.confirm("Материалды жою",Ui.s(m,"title"),()->a.run(()->a.api.request("/materials/"+m.optInt("id"),"DELETE",null,true),r->materials(assignments)));return true;});menu.show();});
            }
            if("assignment".equals(section)&&m.optBoolean("published"))Ui.secondary(card,a.staff()?"Жауаптарды қарау":m.optBoolean("submission_closed")?"Жауапты қарау":"Жұмысты тапсыру",()->showSubmission(m));
        }
        countLabel.setText(loading?"Жүктелуде…":count+" нәтиже");
        if(loading)Ui.text(p,"Материалдар жүктелуде… Қате болса «Жаңарту» басыңыз.");
        else if(count==0)Ui.text(p,"Материал табылмады. Аптаны немесе сүзгіні өзгертіңіз.");
    }
    private void materialDetail(JSONObject m){LinearLayout p=a.page(Ui.s(m,"title"),Ui.s(m,"subject_name"));Ui.secondary(p,"← Кітапхана",()->materials(assignments));Ui.categoryBadge(p,Ui.s(m,"kind"),m.isNull("week")?"Жалпы":m.optInt("week")+"-апта");Ui.text(p,Ui.s(m,"description"));for(JSONObject f:records(m.optJSONArray("files")))file(p,f,Ui.s(m,"title"),null);if(records(m.optJSONArray("files")).isEmpty())Ui.text(p,"Тіркеме жоқ");}
    private void downloadMaterial(JSONObject m){List<JSONObject> files=records(m.optJSONArray("files"));if(files.isEmpty()){a.message("Тіркеме жоқ");return;}a.run(()->{for(JSONObject f:files)a.api.download(f,Ui.s(m,"title"));return true;},done->a.message("Файлдар «Жүктелген файлдар» бөліміне сақталды"));}
    private static boolean matches(JSONObject material,String query){
        if(query.isEmpty())return true;
        for(String field:Arrays.asList("title","description"))
            if(android.icu.lang.UCharacter.foldCase(Ui.s(material,field),true).contains(query))return true;
        for(JSONObject file:records(material.optJSONArray("files")))
            if(android.icu.lang.UCharacter.foldCase(Ui.s(file,"name"),true).contains(query))return true;
        return false;
    }
    private void file(LinearLayout p,JSONObject f,String title,Runnable remove){
        String name=Ui.s(f,"name");int dot=name.lastIndexOf('.');
        String format=dot>=0 && dot+1<name.length()?name.substring(dot+1).toUpperCase(Locale.ROOT):Ui.s(f,"mime");
        Ui.button(p,(format.equals("PDF")?"▤ ":format.matches("DOCX?")?"▣ ":format.matches("PPTX?")?"▥ ":format.matches("PNG|JPG|JPEG")?"▧ ":"≡ ")+name+" · "+format+" · "+Ui.size(f.optLong("size")),()->a.run(()->{String key=fileKey(f);for(Api.LocalFile cached:a.api.downloads())if(fileKey(cached.meta).equals(key))return cached;return a.api.download(f,title);},a::openFile));
        if(remove!=null)Ui.secondary(p,"Тіркемені жою",remove);
    }
    private String fileKey(JSONObject f){String key=Ui.s(f,"download_path");return key.isEmpty()?"/files/"+f.optInt("id")+"/download":key;}
    private void edit(JSONObject m){
        Draft d=new Draft();d.subject=m!=null?m.optInt("subject_id"):subjectId!=0?subjectId:records(a.subjects).get(0).optInt("id");d.week=week>0?String.valueOf(week):"";d.section=assignments?"assignment":"resource";d.kind=assignments?"lab":"lecture";
        JSONObject subject=a.subject(d.subject);d.groups=new ArrayList<>(Ui.intList(subject==null?new JSONArray():subject.optJSONArray("group_ids")));
        if(m!=null){d.id=m.optInt("id");d.title=Ui.s(m,"title");d.description=Ui.s(m,"description");d.week=m.isNull("week")?"":String.valueOf(m.optInt("week"));d.kind=Ui.s(m,"kind");d.section=Ui.s(m,"section");d.deadline=Ui.s(m,"deadline");d.published=m.optBoolean("published");d.groups=new ArrayList<>(Ui.intList(m.optJSONArray("group_ids")));d.files=m.optJSONArray("files");}
        editor=d;renderEditor();
    }
    private EditText draftField(LinearLayout p,String label,String value,boolean multi,Consumer<String> setter){EditText e=Ui.field(p,label,value,multi);watch(e,s->{setter.accept(s);if(editor!=null)editor.dirty=true;});return e;}
    private void renderEditor(){
        final Draft d=editor;if(d==null)return;
        LinearLayout p=a.page(d.id==0?"Жаңа материал":"Материалды өңдеу","Файлдарды қосып, топтарға жариялаңыз");
        Ui.secondary(p,"← Артқа",()->leave(()->materials(assignments)));
        if(d.id==0){
            List<JSONObject> subjects=records(a.subjects);List<String> names=new ArrayList<>();int selected=0;
            for(int i=0;i<subjects.size();i++){names.add(Ui.s(subjects.get(i),"name"));if(subjects.get(i).optInt("id")==d.subject)selected=i;}
            Ui.spinner(p,"Пән",names,selected,i->{JSONObject subject=subjects.get(i);d.subject=subject.optInt("id");d.groups=new ArrayList<>(Ui.intList(subject.optJSONArray("group_ids")));d.dirty=true;renderEditor();});
        }else Ui.text(p,Ui.s(a.subject(d.subject),"name"));
        draftField(p,"Атауы",d.title,false,s->d.title=s);draftField(p,"Сипаттамасы",d.description,true,s->d.description=s);
        draftField(p,"Апта (1–15, жалпы материал үшін бос қалдырыңыз)",d.week,false,s->d.week=s);
        Ui.spinner(p,"Түрі",kindLabels(),Math.max(0,sectionKinds().indexOf(d.kind)),i->{d.kind=sectionKinds().get(i);d.section=assignments?"assignment":"resource";d.dirty=true;});
        Ui.badge(p,assignments?"Тапсырма · зертхана / СРО":"Оқу материалы · дәріс");
        if(assignments){
            Ui.text(p,"◷ Мерзімі: "+(d.deadline.isEmpty()?"Орнатылмаған":Ui.deadline(d.deadline)));
            Ui.secondary(p,"Күн мен уақытты таңдау",()->{
                java.time.ZonedDateTime current=Ui.deadlineTime(d.deadline);
                new android.app.DatePickerDialog(a,(view,y,m,day)->new android.app.TimePickerDialog(a,(clock,h,min)->{
                    d.deadline=java.time.ZonedDateTime.of(y,m+1,day,h,min,current.getSecond(),current.getNano(),java.time.ZoneId.of("Asia/Qyzylorda")).toOffsetDateTime().toString();d.dirty=true;renderEditor();
                },current.getHour(),current.getMinute(),true).show(),current.getYear(),current.getMonthValue()-1,current.getDayOfMonth()).show();
            });
            if(!d.deadline.isEmpty())Ui.secondary(p,"Мерзімді алып тастау",()->{d.deadline="";d.dirty=true;renderEditor();});
        }
        JSONArray available=new JSONArray();JSONObject subject=a.subject(d.subject);List<Integer> allowed=Ui.intList(subject==null?new JSONArray():subject.optJSONArray("group_ids"));
        for(JSONObject g:records(a.groups))if(allowed.contains(g.optInt("id")))available.put(g);
        for(CheckBox c:Ui.selectIds(p,"Қолжетімді топтар",available,d.groups))c.setOnCheckedChangeListener((v,b)->{Integer id=(Integer)c.getTag();if(b&&!d.groups.contains(id))d.groups.add(id);if(!b)d.groups.remove(id);d.dirty=true;});
        CheckBox published=Ui.check(p,"Студенттерге жариялау",d.published);published.setOnCheckedChangeListener((v,b)->{d.published=b;d.dirty=true;});
        for(JSONObject f:records(d.files))file(p,f,d.title,()->a.confirm("Тіркемені жою",Ui.s(f,"name"),()->a.run(()->a.api.request("/files/"+f.optInt("id"),"DELETE",null,true),r->{d.files=without(d.files,f.optInt("id"));renderEditor();})));
        pending(p,d.pending,()->renderEditor());
        Ui.secondary(p,"Файлдар қосу",()->{if(a.busy())return;a.pickFiles(uris->{if(editor!=d)return;for(Uri uri:uris)if(!d.pending.contains(uri))d.pending.add(uri);renderEditor();});});
        Ui.button(p,"Сақтау",()->save(d));
    }
    private JSONArray without(JSONArray files,int id){JSONArray result=new JSONArray();for(JSONObject f:records(files))if(f.optInt("id")!=id)result.put(f);return result;}
    private void pending(LinearLayout p,List<Uri> files,Runnable redraw){for(Uri uri:new ArrayList<>(files)){Ui.text(p,"Жаңа файл: "+displayName(uri));Ui.secondary(p,"Таңдаудан алып тастау",()->{if(a.busy())return;files.remove(uri);redraw.run();});}}
    private String displayName(Uri uri){try(android.database.Cursor c=a.getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst())return c.getString(0)+" · "+a.getContentResolver().getType(uri)+(c.isNull(1)?"":" · "+Ui.size(c.getLong(1)));}catch(Exception ignored){}return "Таңдалған файл";}
    private String signature(Draft d){return Ui.j("subject_id",d.subject,"title",d.title,"description",d.description,"week",d.week,"kind",d.kind,"section",d.section,"deadline",d.deadline,"published",d.published,"groups",Ui.ids(d.groups)).toString();}
    private void save(Draft d){
        if(a.busy())return;Integer w=null;try{if(!d.week.trim().isEmpty())w=Integer.valueOf(d.week.trim());}catch(Exception ignored){}
        if(d.title.trim().isEmpty()||(!d.week.trim().isEmpty()&&(w==null||w<1||w>15))){a.message("Атауын және 1–15 аралығындағы аптаны тексеріңіз");return;}
        if(!d.deadline.trim().isEmpty()&&!Ui.validDeadline(d.deadline.trim())){a.message("Күн мен уақытты таңдаңыз");return;}
        JSONObject body=Ui.j("subject_id",d.subject,"title",d.title.trim(),"description",d.description,"week",w,"kind",d.kind,"section",d.section,"published",d.published,"group_ids",Ui.ids(d.groups),"deadline",d.deadline.trim().isEmpty()?null:d.deadline.trim());
        final String sent=signature(d);
        a.run(()->a.api.object(d.id==0?"/materials":"/materials/"+d.id,d.id==0?"POST":"PATCH",body),saved->{d.id=saved.optInt("id");d.files=saved.optJSONArray("files");d.dirty=!sent.equals(signature(d));renderEditor();uploadMaterial(d);});
    }
    private void uploadMaterial(Draft d){
        if(d.pending.isEmpty()){if(d.dirty){renderEditor();a.message("Жіберілген нұсқа сақталды. Жаңа өзгерістерді де сақтаңыз.");return;}editor=null;a.message("Материал сақталды");materials(assignments);return;}
        Uri uri=d.pending.get(0);a.run(()->a.api.upload("/materials/"+d.id+"/files",uri),f->{if(d.files==null)d.files=new JSONArray();d.files.put(f);d.pending.remove(uri);renderEditor();uploadMaterial(d);});
    }
    public void showSubmission(JSONObject m){Answer s=new Answer();s.material=m;answer=s;renderAnswer();loadAnswer(s);}
    private void loadAnswer(Answer s){a.run(()->{JSONObject fresh=a.api.object("/materials/"+s.material.optInt("id"),"GET",null);long received=android.os.SystemClock.elapsedRealtime();JSONArray rows=a.api.array("/materials/"+s.material.optInt("id")+"/submissions");return new Object[]{fresh,rows,received};},result->{s.material=(JSONObject)result[0];s.received=(Long)result[2];JSONArray rows=(JSONArray)result[1];s.rows=rows;s.own=null;for(JSONObject r:records(rows))if(r.optInt("student_id")==a.user.optInt("id"))s.own=r;if(!s.initialized){s.text=s.own==null?"":Ui.s(s.own,"text");s.saved=s.text;s.initialized=true;}renderAnswer();});}
    private void renderAnswer(){
        Answer s=answer;if(s==null)return;LinearLayout p=a.page(a.staff()?"Студенттердің жауаптары":"Менің жауабым",Ui.s(s.material,"title"));
        Ui.secondary(p,"← Тапсырмалар",()->leave(()->materials(true)));Ui.text(p,Ui.s(s.material,"description"));
        Ui.text(p,"◷ Мерзімі: "+(Ui.s(s.material,"deadline").isEmpty()?"Орнатылмаған":Ui.deadline(Ui.s(s.material,"deadline"))));
        if(!a.staff())Ui.badge(p,Ui.status(Ui.s(s.material,"student_status")));
        Ui.secondary(p,"Жаңарту",()->loadAnswer(s));
        if(a.staff()){
            if(s.rows.length()==0)Ui.text(p,"Әзірге жауап жоқ");
            for(JSONObject r:records(s.rows)){LinearLayout c=Ui.card(p);Ui.title(c,Ui.s(r,"student_name"));Ui.text(c,Ui.s(r,"updated_at"));Ui.text(c,Ui.s(r,"text"));for(JSONObject f:records(r.optJSONArray("files")))file(c,f,Ui.s(s.material,"title"),null);}
            Ui.text(p,"Бағалар «Журнал» бөлімінде қойылады.");return;
        }
        if(!s.initialized){Ui.text(p,"Жауап жүктелуде. Қате болса «Жаңарту» түймесін басыңыз.");return;}
        boolean closed=closed(s);
        deadlineHandler.removeCallbacksAndMessages(null);if(!closed&&!Ui.s(s.material,"deadline").isEmpty())watchDeadline(s);
        EditText text=Ui.field(p,"Жауап мәтіні",s.text,true);text.setEnabled(!closed);watch(text,value->s.text=value);
        if(s.own!=null){Ui.text(p,"Сақталған: "+Ui.s(s.own,"updated_at"));for(JSONObject f:records(s.own.optJSONArray("files")))file(p,f,Ui.s(s.material,"title"),closed?null:()->a.confirm("Жауап файлын жою",Ui.s(f,"name"),()->a.run(()->a.api.request("/submission-files/"+f.optInt("id"),"DELETE",null,true),r->loadAnswer(s))));}
        if(closed){Ui.text(p,"Мерзімі өтті. Жауапты өзгертуге болмайды. Оқытушы мерзімді ұзартса, «Жаңарту» басыңыз.");return;}
        pending(p,s.pending,()->renderAnswer());
        Ui.secondary(p,"Файлдар қосу",()->{if(a.busy())return;a.pickFiles(uris->{if(answer!=s)return;for(Uri uri:uris)if(!s.pending.contains(uri))s.pending.add(uri);renderAnswer();});});
        Ui.text(p,"PDF, Word, мәтін, фото, GIF немесе MP4. Әр файл: 200 МБ дейін.");
        Ui.button(p,"Жауапты жіберу / жаңарту",()->{if(a.busy())return;if(s.text.trim().isEmpty()&&s.pending.isEmpty()&&(s.own==null||records(s.own.optJSONArray("files")).isEmpty())){a.message("Мәтін немесе файл қосыңыз");return;}String value=s.text;a.run(()->a.api.object("/materials/"+s.material.optInt("id")+"/submission","PUT",Ui.j("text",value)),r->{s.own=r;s.saved=value;renderAnswer();uploadAnswer(s);});});
        Ui.text(p,"Баға «Журнал» бөлімінде көрсетіледі.");
    }
    private boolean closed(Answer s){return Rules.submissionClosed(s.material.optBoolean("submission_closed",true),Ui.s(s.material,"deadline"),Ui.s(s.material,"server_now"),Math.max(0,android.os.SystemClock.elapsedRealtime()-s.received));}
    private void watchDeadline(Answer s){deadlineHandler.postDelayed(()->{if(answer!=s)return;if(closed(s))renderAnswer();else watchDeadline(s);},1000);}
    private void uploadAnswer(Answer s){if(s.pending.isEmpty()){a.message("Жауап сақталды");loadAnswer(s);return;}Uri uri=s.pending.get(0);a.run(()->a.api.upload("/submissions/"+s.own.optInt("id")+"/files",uri),f->{s.pending.remove(uri);JSONArray files=s.own.optJSONArray("files");if(files!=null)files.put(f);renderAnswer();uploadAnswer(s);});}
    public void downloads(){LinearLayout p=a.page("Жүктелгендер","Жеке аккаунтқа сақталған офлайн файлдар");a.run(()->a.api.downloads(),files->{if(files.isEmpty())Ui.text(p,"Әзірге сақталған файл жоқ");for(Api.LocalFile f:files){LinearLayout c=Ui.card(p);Ui.title(c,Ui.s(f.meta,"name"));Ui.text(c,f.title);Ui.button(c,"Файлды ашу",()->a.openFile(f));Ui.secondary(c,"Телефоннан жою",()->a.confirm("Сақталған файлды жою",Ui.s(f.meta,"name"),()->a.run(()->{a.api.deleteDownload(f);return true;},r->downloads())));}});}
}



