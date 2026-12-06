/*
 * TrafficPolicy: the little language of the SmartTraffic agent.
 * One rule says: WHEN <condition> THEN <one or more actions>;
 *
 *   rule HeavyQueue when queue(A1) > 20 for 3 readings then extendGreen(A1, 15);
 *
 * The package (traffic.dsl.gen) comes from this file's directory, so no @header is needed.
 */
grammar TrafficPolicy;

program  : ruleDef+ EOF ;

// 'ruleDef', not 'rule': a parser rule named 'rule' would generate a class called RuleContext,
// which clashes with ANTLR's own org.antlr.v4.runtime.RuleContext.
ruleDef  : 'rule' ID 'when' expr 'then' action (',' action)* ';' ;

// Alternatives are listed from highest to lowest precedence: not > and > or.
expr     : 'not' expr                                          # Not
         | expr 'and' expr                                     # And
         | expr 'or' expr                                      # Or
         | '(' expr ')'                                        # Parens
         | METRIC '(' ID ')' CMP NUMBER ('for' NUMBER 'readings')?   # Compare
         | FLAG '(' ID ')'                                     # Flag
         | 'time' 'between' TIME 'and' TIME                    # TimeWindow
         ;

action   : 'extendGreen'   '(' ID ',' NUMBER ')'               # ExtendGreen
         | 'shortenGreen'  '(' ID ',' NUMBER ')'               # ShortenGreen
         | 'clearRoute'    '(' ID ',' ID ')'                   # ClearRoute
         | 'reroute'       '(' ID ',' ID ')'                   # Reroute
         | 'markDegraded'  '(' ID ')'                          # MarkDegraded
         | 'useCycle'      '(' ID ',' CYCLE ')'                # UseCycle
         | 'addWalkPhase'  '(' ID ')'                          # AddWalkPhase
         | 'flashingYellow' '(' ID ')'                         # FlashingYellow
         | 'resume'        '(' ID ')'                          # Resume
         | 'alert'         '(' STRING ')'                      # Alert
         ;

METRIC : 'queue' | 'speed' | 'silence' ;
FLAG   : 'emergency' | 'accident' | 'pedestrian' ;
CYCLE  : 'short' | 'normal' | 'long' ;
CMP    : '>=' | '<=' | '==' | '!=' | '>' | '<' ;
TIME   : [0-9] [0-9] ':' [0-9] [0-9] ;
NUMBER : [0-9]+ ('.' [0-9]+)? ;
ID     : [A-Za-z_] [A-Za-z_0-9]* ;
STRING : '"' ~["\r\n]* '"' ;

LINE_COMMENT : '//' ~[\r\n]* -> skip ;
WS           : [ \t\r\n]+ -> skip ;
